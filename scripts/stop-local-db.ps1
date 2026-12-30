#Requires -Version 7.0
. "$PSScriptRoot/common.ps1"
$config=Get-LocalConfig
if (!(Test-ProjectMySql $config)) { throw '本项目的数据库未启动或实例不匹配，未执行关闭。' }
# mysqladmin 返回时 InnoDB 可能仍持有数据文件。只等待当前已核对实例退出。
$pidText = (Get-Content -LiteralPath (Join-Path $LocalDirectory 'mysql-server.pid') -Raw).Trim()
if ($pidText -notmatch '^[1-9][0-9]{0,9}$') { throw '数据库进程编号无效，未执行关闭。' }
$server = Get-Process -Id ([int]$pidText) -ErrorAction Stop
if ($server.Path -ne (Join-Path $config.mysqlBin 'mysqld.exe')) { throw '数据库程序路径不匹配，未执行关闭。' }
& (Join-Path $config.mysqlBin 'mysqladmin.exe') "--defaults-file=$LocalDirectory/mysql-admin.cnf" shutdown
if ($LASTEXITCODE -ne 0) { throw '未能关闭隔离MySQL，未操作其他服务。' }
if (!$server.WaitForExit(60000)) { throw 'MySQL 正在关闭，尚未释放数据文件。请勿立即重启。' }
Write-Host '隔离MySQL已关闭，数据保留。'
