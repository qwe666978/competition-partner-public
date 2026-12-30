#Requires -Version 7.0
param([switch]$BrowserTests)
. "$PSScriptRoot/common.ps1"
& "$PSScriptRoot/start-local-db.ps1"
$null = Set-BackendEnvironment -TestDatabase:$BrowserTests

# 浏览器回归仅使用测试库和独立文件目录，外部服务始终关闭。
$env:PRIVATE_REVIEWS_ENABLED = 'true'
$env:REVIEW_SCORE_SHARING_ENABLED = 'true'
if ($BrowserTests) {
    $env:SERVER_PORT = '18080'
    $env:ESPORTS_ENABLED = 'false'
    $env:REVIEW_DISCLOSURE_ENABLED = 'false'
    $env:REVIEW_APPEALS_ENABLED = 'false'
    $env:REVIEW_APPEAL_ACCESS_ENABLED = 'false'
    $env:REVIEW_APPEAL_DECISIONS_ENABLED = 'false'
    $env:ASSISTANT_ENABLED = 'false'
    $env:CP_RECOVERY_MAIL_ENABLED = 'false'
    $env:DEEPSEEK_API_KEY = ''
    $env:CP_RECOVERY_MAIL_API_KEY = ''
} else {
    $env:ESPORTS_ENABLED = 'true'
    $env:REVIEW_DISCLOSURE_ENABLED = 'true'
    $env:REVIEW_APPEALS_ENABLED = 'true'
    $env:REVIEW_APPEAL_ACCESS_ENABLED = 'true'
    $env:REVIEW_APPEAL_DECISIONS_ENABLED = 'true'
}
Invoke-ProjectMaven -MavenArguments @('spring-boot:run')
