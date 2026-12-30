#Requires -Version 7.0
[CmdletBinding()]
param([switch]$Ci,[switch]$AppealReviewer)
. "$PSScriptRoot/common.ps1"

# Browser tests only. Always provision a new identity in the test schema.
$credentialName=if($AppealReviewer){'appeal-reviewer-account'}else{'reviewer-account'}
$credentialPath=Join-Path $LocalDirectory "$credentialName.json"
$pendingPath=Join-Path $LocalDirectory "$credentialName.pending.json"
$lock=$null
$exitCode=1
$previousMysqlPassword=[Environment]::GetEnvironmentVariable('MYSQL_PWD','Process')

function Invoke-ReviewerSql([string]$Sql) {
    if ($Ci) {
        $output=$Sql | & docker exec -i --env MYSQL_PWD cp-mysql mysql -ucp_app '--database=competition_partner_test' '--batch' '--skip-column-names' '--default-character-set=utf8mb4' 2>&1
    } else {
        $output=$Sql | & (Join-Path $config.mysqlBin 'mysql.exe') "--defaults-file=$LocalDirectory/mysql-client.cnf" '--host=127.0.0.1' '--port=13306' '--user=cp_app' '--database=competition_partner_test' '--batch' '--skip-column-names' '--default-character-set=utf8mb4' 2>&1
    }
    if ($global:LASTEXITCODE -ne 0) { throw 'DATABASE_STEP_FAILED' }
    return $output
}

function New-PrivateCredentialFile([string]$Path,[string]$Json) {
    $empty=[IO.File]::Open($Path,'CreateNew','Write','None')
    $empty.Dispose()
    if ($IsWindows) {
        $identity=[Security.Principal.WindowsIdentity]::GetCurrent().Name
        & icacls.exe $Path '/inheritance:r' '/grant:r' "${identity}:F" | Out-Null
    } else { & chmod '600' '--' $Path }
    if ($global:LASTEXITCODE -ne 0) { throw 'CREDENTIAL_PERMISSIONS_FAILED' }
    [IO.File]::WriteAllText($Path,$Json,[Text.UTF8Encoding]::new($false))
}

try {
    if ($Ci) {
        if ($env:CI -ne 'true' -or $env:GITHUB_ACTIONS -ne 'true' -or $env:SPRING_PROFILES_ACTIVE -ne 'local' -or
            $env:DB_USER -ne 'cp_app' -or !$env:DB_PASSWORD -or
            $env:DB_URL -notmatch '^jdbc:mysql://127\.0\.0\.1:13306/competition_partner_test\?') { throw 'CI_ENVIRONMENT_NOT_LOCAL_TEST' }
        $null=Get-Command docker -ErrorAction Stop
        $env:MYSQL_PWD=$env:DB_PASSWORD
    } else {
        $config=Get-LocalConfig
        if (!(Test-ProjectMySql $config) -or $env:CP_BROWSER_TEST -ne '1') {
            throw 'LOCAL_BROWSER_TEST_REQUIRED'
        }
    }
    New-Item -ItemType Directory -Path $LocalDirectory -Force | Out-Null
    $lockName=if($AppealReviewer){'appeal-reviewer-setup.lock'}else{'reviewer-setup.lock'}
    $lock=[IO.File]::Open((Join-Path $LocalDirectory $lockName),'OpenOrCreate','ReadWrite','None')
    # Require the new schema before creating any identity. This does not perform a migration itself.
    $version=@(Invoke-ReviewerSql 'SELECT MAX(CAST(version AS UNSIGNED)) FROM flyway_schema_history WHERE success=1;')
    if ([int]$version[-1] -lt 5) { throw 'START_UPDATED_BACKEND_FIRST' }
    $health=Invoke-RestMethod -Uri 'http://127.0.0.1:18080/actuator/health' -TimeoutSec 10
    if ($health.status -ne 'UP') { throw 'BACKEND_NOT_READY' }

    if (Test-Path -LiteralPath $credentialPath) {
        $existing=Get-Content -LiteralPath $credentialPath -Raw | ConvertFrom-Json
        if ([string]$existing.userId -notmatch '^[1-9][0-9]{0,18}$' -or [string]$existing.email -notmatch '^reviewer-[a-f0-9]{32}@example\.test$' -or
            $existing.password -isnot [string] -or $existing.password.Length -lt 12 -or
            [Text.Encoding]::UTF8.GetByteCount($existing.password) -gt 72) { throw 'EXISTING_CREDENTIALS_NOT_EXPECTED' }
        $count=@(Invoke-ReviewerSql "SELECT COUNT(*) FROM users u JOIN user_roles r ON r.user_id=u.id JOIN local_role_provisioning p ON p.user_id=u.id WHERE u.id=$($existing.userId) AND u.email_normalized='$($existing.email)' AND u.status='ACTIVE' AND r.role='MODERATOR' AND p.role='MODERATOR' AND p.source='LOCAL_TEST_SCRIPT';")
        if ([string]$count[-1] -ne '1') { throw 'EXISTING_ACCOUNT_ROLE_CHANGED' }
        Write-Host "本地审核员已存在；未重新创建或恢复权限。凭据文件：$credentialPath"
        $exitCode=0
    } else {
        if (Test-Path -LiteralPath $pendingPath) { throw 'PREVIOUS_SETUP_INCOMPLETE' }
        $bytes=[byte[]]::new(24)
        [Security.Cryptography.RandomNumberGenerator]::Fill($bytes)
        $credential=[ordered]@{
            email=('reviewer-'+[Guid]::NewGuid().ToString('N')+'@example.test')
            password=('Review-'+[Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+','-').Replace('/','_'))
            userId=$null
            role='MODERATOR'
            purpose='BROWSER_TEST_ONLY'
            createdAt=[DateTimeOffset]::Now.ToString('o')
        }
        New-PrivateCredentialFile $pendingPath ($credential | ConvertTo-Json)
        $csrf=Invoke-RestMethod -Uri 'http://127.0.0.1:18080/api/v1/auth/csrf' -SessionVariable webSession -TimeoutSec 10
        $headers=@{}; $headers[$csrf.data.headerName]=$csrf.data.token
        $nickname=if($AppealReviewer){'本地独立申诉审核员'}else{'本地审核员'}
        $registration=@{email=$credential.email;password=$credential.password;nickname=$nickname;ageBand='ADULT'} | ConvertTo-Json
        $registered=Invoke-RestMethod -Uri 'http://127.0.0.1:18080/api/v1/auth/register' -Method Post -WebSession $webSession -Headers $headers -ContentType 'application/json; charset=utf-8' -Body $registration -TimeoutSec 20
        $id=[string]$registered.data.id
        if ($id -notmatch '^[1-9][0-9]{0,18}$') { throw 'INVALID_NEW_IDENTITY' }
        $null=[long]::Parse($id)
        $credential.userId=$id
        [IO.File]::WriteAllText($pendingPath,($credential | ConvertTo-Json),[Text.UTF8Encoding]::new($false))
        $email=$credential.email # Only the generated ASCII address and a checked numeric ID enter this fixed SQL.
        $sql=@"
START TRANSACTION;
SELECT id FROM users WHERE id=$id AND email_normalized='$email' AND status='ACTIVE' FOR UPDATE;
INSERT INTO local_role_provisioning(user_id,role,source)
VALUES((SELECT id FROM users WHERE id=$id AND email_normalized='$email' AND status='ACTIVE'),'MODERATOR','LOCAL_TEST_SCRIPT');
INSERT INTO user_roles(user_id,role) VALUES($id,'MODERATOR');
UPDATE users SET security_version=security_version+1 WHERE id=$id AND email_normalized='$email';
COMMIT;
SELECT COUNT(*) FROM users u JOIN user_roles r ON r.user_id=u.id JOIN local_role_provisioning p ON p.user_id=u.id WHERE u.id=$id AND u.email_normalized='$email' AND r.role='MODERATOR' AND p.role='MODERATOR';
"@
        $result=@(Invoke-ReviewerSql $sql)
        if ([string]$result[-1] -ne '1') { throw 'ROLE_NOT_CONFIRMED' }
        # Both literal paths are fixed files in the project .local directory; never overwrite existing credentials.
        foreach ($path in @($pendingPath,$credentialPath)) {
            if (![IO.Path]::GetFullPath($path).StartsWith([IO.Path]::GetFullPath($LocalDirectory)+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)) { throw 'UNEXPECTED_CREDENTIAL_PATH' }
        }
        Move-Item -LiteralPath $pendingPath -Destination $credentialPath -ErrorAction Stop
        Write-Host "已创建独立的本地审核员。凭据只写入受限文件：$credentialPath"
        Write-Host '未核验真实邮箱或年龄；此角色不是生产管理员。请勿上传或截图凭据文件。'
        $exitCode=0
    }
} catch {
    # Never echo request bodies, database configuration, passwords or native error output.
    Write-Host '审核员准备未完成。先确认已更新后端、V5迁移和本地数据库；如有pending凭据请保留并按文档恢复，不自动覆盖或给已有用户提权。' -ForegroundColor Red
    Write-Host ('错误类型：'+$_.Exception.GetType().Name)
} finally {
    if ($lock) { $lock.Dispose() }
    [Environment]::SetEnvironmentVariable('MYSQL_PWD',$previousMysqlPassword,'Process')
}
exit $exitCode
