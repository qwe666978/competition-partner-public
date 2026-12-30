#Requires -Version 7.0
param([Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$UserId,[ValidateSet('MODERATOR','ADMIN')][string]$Role='MODERATOR')
. "$PSScriptRoot/common.ps1"
$cfg=Get-LocalConfig;$saved=$env:MYSQL_PWD
try{
 $env:MYSQL_PWD=$cfg.appPassword
 $arguments=@('--no-defaults','--host=127.0.0.1','--port=13306','--user=cp_app','--database=competition_partner_test','-N','-B','--default-character-set=utf8mb4')
 $check=@(& (Join-Path $cfg.mysqlBin 'mysql.exe') @arguments "--execute=SELECT COUNT(*) FROM users WHERE id=$UserId AND status='ACTIVE' AND age_band='ADULT' AND email_normalized LIKE 'appeal-browser-%@example.test';")
 if($LASTEXITCODE -ne 0 -or $check[-1] -ne '1'){throw '只允许明确合成的隔离测试账号'}
 & (Join-Path $cfg.mysqlBin 'mysql.exe') @arguments "--execute=INSERT INTO user_roles(user_id,role) VALUES($UserId,'$Role');" | Out-Null
 if($LASTEXITCODE){throw '合成测试角色准备失败'}
 @{synthetic=$true;role=$Role}|ConvertTo-Json -Compress
}finally{$env:MYSQL_PWD=$saved}
