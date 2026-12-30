$ErrorActionPreference = 'Stop'
$ProjectRoot = Split-Path $PSScriptRoot -Parent
$LocalDirectory = Join-Path $ProjectRoot '.local'

. "$PSScriptRoot/private-local-directory.ps1"

function Test-DatabaseListener {
    return 13306 -in [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners().Port
}

function Test-ProjectMySql($Config) {
    if (!(Test-DatabaseListener)) { return $false }
    $client = Join-Path $Config.mysqlBin 'mysql.exe'
    $dir = & $client "--defaults-file=$LocalDirectory/mysql-client.cnf" '--connect-timeout=2' '--protocol=TCP' '--batch' '--raw' '--skip-column-names' '--execute=SELECT @@datadir' 2>$null
    if ($LASTEXITCODE -ne 0 -or !$dir) { return $false }
    $expected = [IO.Path]::GetFullPath((Join-Path $LocalDirectory 'mysql'))
    return [IO.Path]::TrimEndingDirectorySeparator([IO.Path]::GetFullPath([string]$dir)) -eq $expected
}

function Start-IsolatedMySql($Config, [string]$Bootstrap) {
    if (Test-DatabaseListener) { throw '13306 端口已占用，不能启动本项目的数据库。' }
    $arguments = @('"--defaults-file=' + $LocalDirectory + '/mysql.cnf"')
    if ($Bootstrap) { $arguments += '"--init-file=' + $Bootstrap + '"' }
    $process = Start-Process -FilePath (Join-Path $Config.mysqlBin 'mysqld.exe') -ArgumentList $arguments -WindowStyle Hidden -PassThru
    for ($i = 0; $i -lt 60; $i++) {
        if ($process.HasExited) { break }
        if (Test-ProjectMySql $Config) { return }
        Start-Sleep -Seconds 1
    }
    throw 'MySQL 未就绪或数据目录不匹配，请检查 .local/mysql-error.log。切勿分享配置和密码。'
}

function Get-LocalConfig {
    Initialize-PrivateLocalDirectory $LocalDirectory
    $path = Join-Path $LocalDirectory 'environment.json'
    if (!(Test-Path -LiteralPath $path)) { throw '请先运行 scripts/init-local-db.ps1。' }
    $config=Get-Content -LiteralPath $path -Raw | ConvertFrom-Json
    if ($config.initializationState -ne 'READY') { throw '本地数据库初始化未完成，不能启动应用。请检查.local初始化日志并按 docs/setup.md 恢复；不要删除已有数据库。' }
    foreach ($requiredFile in @('mysql.cnf','mysql-client.cnf','mysql-admin.cnf')) {
        if (!(Test-Path -LiteralPath (Join-Path $LocalDirectory $requiredFile))) { throw "本地配置缺少${requiredFile}，不能视为初始化完成。" }
    }
    $config
}

function Set-BackendEnvironment([switch]$TestDatabase) {
    $config = Get-LocalConfig
    if (!(Test-ProjectMySql $config)) { throw '数据库未就绪或目录不匹配，请先启动本项目的 MySQL。' }
    $folder = if ($TestDatabase) { 'test-evidence' } else { 'private-evidence' }
    $env:EVIDENCE_LOCAL_ROOT = Join-Path $LocalDirectory $folder
    $env:SERVER_ADDRESS = '127.0.0.1'
    $env:SERVER_PORT = '8080'
    $env:JAVA_HOME = $config.javaHome
    $env:SPRING_PROFILES_ACTIVE = 'local'
    $database = if ($TestDatabase) { 'competition_partner_test' } else { 'competition_partner' }
    $env:DB_URL = "jdbc:mysql://127.0.0.1:13306/${database}?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectionTimeZone=UTC&forceConnectionTimeZoneToSession=true"
    $env:DB_USER = 'cp_app'
    $env:DB_PASSWORD = $config.appPassword
    $env:DB_MIGRATION_USER = 'cp_migrator'
    $env:DB_MIGRATION_PASSWORD = $config.migrationPassword
    $config
}

function Invoke-ProjectMaven {
    param([string[]]$MavenArguments)
    $config = Get-LocalConfig
    $env:JAVA_HOME = $config.javaHome
    Push-Location (Join-Path $ProjectRoot 'backend')
    try {
        & $config.mavenPath "-Dmaven.repo.local=$ProjectRoot\.cache\m2" '-B' '-ntp' @MavenArguments
        if ($LASTEXITCODE -ne 0) { throw "Maven执行失败，退出码 $LASTEXITCODE" }
    } finally { Pop-Location }
}
