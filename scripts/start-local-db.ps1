#Requires -Version 7.0
. "$PSScriptRoot/common.ps1"
$config = Get-LocalConfig
if (!(Test-ProjectMySql $config)) { Start-IsolatedMySql -Config $config }
Write-Host '本项目的 MySQL 已就绪。'
