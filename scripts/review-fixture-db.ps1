#Requires -Version 7.0
. "$PSScriptRoot/common.ps1"

# 调用脚本先校验合成账号和团队。本地只使用本副本的 MySQL，CI 只使用浏览器测试容器。
function Invoke-ReviewFixtureSql {
    param([Parameter(Mandatory)][string]$Sql)
    $options = @('--batch', '--skip-column-names', '--default-character-set=utf8mb4')
    if ($env:GITHUB_ACTIONS -eq 'true') {
        if ($env:CI -ne 'true' -or $env:SPRING_PROFILES_ACTIVE -ne 'local' -or
            $env:DB_USER -ne 'cp_app' -or !$env:DB_PASSWORD -or
            $env:DB_URL -notmatch '^jdbc:mysql://127\.0\.0\.1:13306/competition_partner_test\?') {
            throw 'CI_ENVIRONMENT_NOT_LOCAL_TEST'
        }
        $saved = $env:MYSQL_PWD
        try {
            $env:MYSQL_PWD = $env:DB_PASSWORD
            $Sql | & docker exec -i --env MYSQL_PWD cp-mysql mysql -ucp_app --database=competition_partner_test @options
            if ($LASTEXITCODE -ne 0) { throw '浏览器测试容器执行失败' }
        } finally { $env:MYSQL_PWD = $saved }
        return
    }
    $config = Get-LocalConfig
    $client = Join-Path $config.mysqlBin 'mysql.exe'
    $connection = @("--defaults-file=$LocalDirectory/mysql-client.cnf", '--protocol=TCP',
        '--host=127.0.0.1', '--user=cp_app', '--database=competition_partner_test')
    $directory = & $client @connection @options --raw '--execute=SELECT @@datadir'
    if ($LASTEXITCODE -ne 0 -or !$directory -or
        [IO.Path]::GetFullPath($directory).TrimEnd('\') -ine (Join-Path $LocalDirectory 'mysql')) {
        throw '未连接到本副本的 MySQL，拒绝构造评价测试数据'
    }
    $Sql | & $client @connection @options
    if ($LASTEXITCODE -ne 0) { throw '本地评价测试数据执行失败' }
}
