#Requires -Version 7.0
[CmdletBinding()]
param(
 [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$OwnerId,
 [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$PartnerId,
 [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$TeamId
)
. "$PSScriptRoot/common.ps1"
$cfg=Get-LocalConfig;$saved=$env:MYSQL_PWD
try {
 $env:MYSQL_PWD=$cfg.appPassword
 $args=@('--no-defaults','--host=127.0.0.1','--port=13306','--user=cp_app','--database=competition_partner_test','-N','-B','--default-character-set=utf8mb4')
 $check="SELECT COUNT(*) FROM team_memberships m JOIN users u ON u.id=m.user_id JOIN team_revisions r ON r.team_id=m.team_id WHERE m.team_id=$TeamId AND m.user_id IN ($OwnerId,$PartnerId) AND u.email_normalized LIKE 'appeal-browser-%@example.test' AND r.name='合成窗口团队（非真实）';"
 $valid=@(& (Join-Path $cfg.mysqlBin 'mysql.exe') @args "--execute=$check")
 if($LASTEXITCODE -ne 0 -or $valid[-1] -ne '2'){throw '只允许本脚本隔离测试库的明确合成双方和团队'}
 $sql="UPDATE review_score_disclosures SET first_displayed_at=UTC_TIMESTAMP(6)-INTERVAL 15 DAY WHERE team_id=$TeamId AND reviewer_id=$OwnerId AND reviewee_id=$PartnerId; SELECT ROW_COUNT();"
 $changed=@(& (Join-Path $cfg.mysqlBin 'mysql.exe') @args "--execute=$sql")
 if($LASTEXITCODE -ne 0 -or $changed[-1] -ne '1'){throw '未更新唯一合成首次展示记录'}
 @{synthetic=$true;expired=$true}|ConvertTo-Json -Compress
}finally{$env:MYSQL_PWD=$saved}
