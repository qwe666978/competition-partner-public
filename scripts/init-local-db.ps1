#Requires -Version 7.0
param(
    [string]$MySqlBin = (Join-Path $env:ProgramFiles 'MySQL/MySQL Server 8.0/bin'),
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$MavenPath = (Get-Command mvn.cmd -CommandType Application -ErrorAction SilentlyContinue).Source
)
. "$PSScriptRoot/common.ps1"
if (!$IsWindows) { throw '该脚本需要 Windows 和 PowerShell 7。' }
if (!$JavaHome -or !$MavenPath) { throw '请设置 JAVA_HOME 并将 mvn.cmd 加入 PATH，或指定 -JavaHome 和 -MavenPath。' }
foreach ($tool in @((Join-Path $MySqlBin 'mysqld.exe'),(Join-Path $MySqlBin 'mysql.exe'),(Join-Path $MySqlBin 'mysqladmin.exe'),(Join-Path $JavaHome 'bin/java.exe'),$MavenPath)) {
    if (!(Test-Path -LiteralPath $tool -PathType Leaf)) { throw "找不到工具 $tool。可通过脚本参数指定已有安装。" }
}
$MySqlBin = (Resolve-Path -LiteralPath $MySqlBin).Path
$JavaHome = (Resolve-Path -LiteralPath $JavaHome).Path
$MavenPath = (Resolve-Path -LiteralPath $MavenPath).Path
Initialize-PrivateLocalDirectory $LocalDirectory
if (Test-Path -LiteralPath (Join-Path $LocalDirectory 'environment.json')) {
    $null=Get-LocalConfig
    Write-Host '隔离数据库配置已存在，未重新初始化。可运行 scripts/start-local-db.ps1。'
    exit 0
}
if (Test-Path -LiteralPath (Join-Path $LocalDirectory 'environment.pending.json')) { throw '上次初始化中断，存在environment.pending.json；未覆盖任何文件。请按 docs/setup.md 检查日志及受限配置后恢复。' }
if (Test-Path -LiteralPath (Join-Path $LocalDirectory 'mysql')) { throw '已有数据库目录但缺少配置；请人工检查，脚本不会覆盖或删除。' }
if (Test-DatabaseListener) { throw '13306 端口已占用，未改动任何服务。' }
function New-Secret {
    $bytes = New-Object byte[] 32
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    -join ($bytes | ForEach-Object { $_.ToString('x2') })
}
$config = [ordered]@{ mysqlBin=$MySqlBin; javaHome=$JavaHome; mavenPath=$MavenPath; rootPassword=(New-Secret); appPassword=(New-Secret); migrationPassword=(New-Secret); adminPassword=(New-Secret) }
$config | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $LocalDirectory 'environment.pending.json') -Encoding utf8
$dataDirectory = Join-Path $LocalDirectory 'mysql'
$logPath = Join-Path $LocalDirectory 'mysql-error.log'
& (Join-Path $MySqlBin 'mysqld.exe') '--no-defaults' '--initialize-insecure' "--basedir=$(Split-Path $MySqlBin -Parent)" "--datadir=$dataDirectory" "--log-error=$logPath"
if ($LASTEXITCODE -ne 0) { throw 'MySQL初始化失败。查看.local/mysql-error.log，脚本不会自动删除数据。' }
$localForward = $LocalDirectory.Replace('\','/')
@"
[mysqld]
basedir="$((Split-Path $MySqlBin -Parent).Replace('\','/'))"
datadir="$localForward/mysql"
port=13306
bind-address=127.0.0.1
# Standalone local instance only. V58 creates a trigger with a schema-scoped
# migrator. Keep SUPER out of both accounts. Backups use logical dumps.
skip-log-bin
mysqlx=0
skip-name-resolve
innodb-buffer-pool-size=128M
log-error="$localForward/mysql-error.log"
pid-file="$localForward/mysql-server.pid"
default-time-zone=+00:00
"@ | Set-Content -LiteralPath (Join-Path $LocalDirectory 'mysql.cnf') -Encoding utf8NoBOM
$bootstrap = Join-Path $LocalDirectory 'bootstrap.sql'
@"
ALTER USER 'root'@'localhost' IDENTIFIED BY '$($config.rootPassword)';
CREATE DATABASE competition_partner CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE competition_partner_test CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'cp_app'@'127.0.0.1' IDENTIFIED BY '$($config.appPassword)';
CREATE USER 'cp_migrator'@'127.0.0.1' IDENTIFIED BY '$($config.migrationPassword)';
CREATE USER 'cp_local_admin'@'127.0.0.1' IDENTIFIED BY '$($config.adminPassword)';
GRANT SHUTDOWN ON *.* TO 'cp_local_admin'@'127.0.0.1';
GRANT SELECT,INSERT,UPDATE,DELETE ON competition_partner.* TO 'cp_app'@'127.0.0.1';
GRANT SELECT,INSERT,UPDATE,DELETE ON competition_partner_test.* TO 'cp_app'@'127.0.0.1';
GRANT ALL PRIVILEGES ON competition_partner.* TO 'cp_migrator'@'127.0.0.1';
GRANT ALL PRIVILEGES ON competition_partner_test.* TO 'cp_migrator'@'127.0.0.1';
"@ | Set-Content -LiteralPath $bootstrap -Encoding ascii
@"
[client]
host=127.0.0.1
port=13306
user=cp_app
password=$($config.appPassword)
"@ | Set-Content -LiteralPath (Join-Path $LocalDirectory 'mysql-client.cnf') -Encoding ascii
@"
[client]
host=127.0.0.1
port=13306
user=cp_local_admin
password=$($config.adminPassword)
"@ | Set-Content -LiteralPath (Join-Path $LocalDirectory 'mysql-admin.cnf') -Encoding ascii
Start-IsolatedMySql -Config $config -Bootstrap $bootstrap
Remove-Item -LiteralPath $bootstrap
$config.initializationState='READY'
$config | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $LocalDirectory 'environment.json') -Encoding utf8
Remove-Item -LiteralPath (Join-Path $LocalDirectory 'environment.pending.json')
Write-Host '隔离MySQL已就绪：127.0.0.1:13306。应用库和测试库已分开，未改动MySQL80服务。凭据仅保存在受限.local目录。'
