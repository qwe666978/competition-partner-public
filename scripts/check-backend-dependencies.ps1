param([string]$DependencyFile = "$PSScriptRoot/../.local/backend-dependencies.txt")
$ErrorActionPreference='Stop'
if (!(Test-Path -LiteralPath $DependencyFile)) { throw '请先用 Maven dependency:list 生成依赖清单，详见 docs/setup.md。' }
$packages=@()
foreach ($line in Get-Content -LiteralPath $DependencyFile) {
    if ($line -match '^\s+([^:\s]+):([^:\s]+):jar:(?:[^:\s]+:)?([^:\s]+):(compile|runtime|test)(?:\s|$)') {
        $packages+=@{ package=@{ ecosystem='Maven'; name="$($Matches[1]):$($Matches[2])" }; version=$Matches[3] }
    }
}
if ($packages.Count -eq 0) { throw '依赖清单没有可扫描条目，不能视为检查通过。' }
$results=@()
for ($offset=0; $offset -lt $packages.Count; $offset+=100) {
    $end=[Math]::Min($offset+99,$packages.Count-1)
    $batch=@($packages[$offset..$end])
    $response=Invoke-RestMethod -Method Post -Uri 'https://api.osv.dev/v1/querybatch' -ContentType 'application/json' -Body (@{ queries=$batch } | ConvertTo-Json -Depth 8) -TimeoutSec 60
    if ($response.results.Count -ne $batch.Count) { throw '漏洞数据库返回不完整，不能视为检查通过。' }
    for ($i=0; $i -lt $batch.Count; $i++) {
        foreach ($vulnerability in $response.results[$i].vulns) {
            $results+=[ordered]@{ package=$batch[$i].package.name; version=$batch[$i].version; advisory=$vulnerability.id }
        }
    }
}
$report=[ordered]@{ checkedAt=[DateTimeOffset]::UtcNow.ToString('o'); source='OSV querybatch'; packageCount=$packages.Count; findings=@($results) }
$report | ConvertTo-Json -Depth 6 | Set-Content -LiteralPath (Join-Path (Split-Path $DependencyFile -Parent) 'backend-vulnerability-report.json') -Encoding utf8
Write-Host "已检查 $($packages.Count) 个 Maven 依赖，发现 $($results.Count) 条公开漏洞记录。只反映该数据源当前记录，不是完整安全认证。"
if ($results.Count -gt 0) {
    $results | Format-Table package,version,advisory
    throw '依赖安全检查发现问题，需修复或记录正式风险处置后再发布。'
}
