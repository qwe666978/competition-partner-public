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
 $arguments=@('--no-defaults','--host=127.0.0.1','--port=13306','--user=cp_app','--database=competition_partner_test','-N','-B','--default-character-set=utf8mb4')
 $check="SELECT COUNT(*) FROM team_memberships m JOIN users u ON u.id=m.user_id JOIN team_revisions r ON r.team_id=m.team_id WHERE m.team_id=$TeamId AND m.user_id IN ($OwnerId,$PartnerId) AND u.email_normalized LIKE 'appeal-browser-%@example.test' AND r.name='合成窗口团队（非真实）';"
 $valid=@(& (Join-Path $cfg.mysqlBin 'mysql.exe') @arguments "--execute=$check")
 if($LASTEXITCODE -ne 0 -or $valid[-1] -ne '2'){throw '清理只允许本轮测试库合成双方及团队，不处理其他数据'}
 $sql=@"
START TRANSACTION;
SELECT s.id,e.id,e.series_id INTO @scope,@event,@series FROM teams t JOIN competition_scopes s ON s.id=t.scope_id JOIN competition_events e ON e.id=s.event_id WHERE t.id=$TeamId;
DELETE n FROM notifications n JOIN review_appeals a ON a.id=n.review_appeal_id WHERE a.team_id=$TeamId;
DELETE t FROM review_appeal_decision_audit t JOIN review_appeals a ON a.id=t.appeal_id WHERE a.team_id=$TeamId;
DELETE t FROM review_appeal_decision_commands t JOIN review_appeals a ON a.id=t.appeal_id WHERE a.team_id=$TeamId;
DELETE t FROM review_appeal_decisions t JOIN review_appeals a ON a.id=t.appeal_id WHERE a.team_id=$TeamId;
DELETE t FROM review_appeal_access_audit t JOIN review_appeals a ON a.id=t.appeal_id WHERE a.team_id=$TeamId;
DELETE t FROM review_appeal_claim_commands t JOIN review_appeals a ON a.id=t.appeal_id WHERE a.team_id=$TeamId;
DELETE t FROM review_appeal_assignments t JOIN review_appeals a ON a.id=t.appeal_id WHERE a.team_id=$TeamId;
DELETE t FROM review_appeal_authorizations t JOIN review_appeals a ON a.id=t.appeal_id WHERE a.team_id=$TeamId;
DELETE FROM business_idempotency WHERE actor_user_id IN ($OwnerId,$PartnerId) AND target_id=$TeamId AND operation='REVIEW_APPEAL_AUTH';
DELETE FROM review_appeals WHERE team_id=$TeamId;
DELETE FROM review_score_disclosures WHERE team_id=$TeamId;
DELETE FROM review_score_sharing_commands WHERE team_id=$TeamId;
DELETE FROM review_score_sharing WHERE team_id=$TeamId;
DELETE FROM review_scores WHERE team_id=$TeamId;
DELETE FROM collaboration_reviews WHERE team_id=$TeamId;
DELETE FROM review_cooperation_windows WHERE team_id=$TeamId;
DELETE FROM business_idempotency WHERE actor_user_id IN ($OwnerId,$PartnerId) AND target_id=$TeamId AND operation IN ('REVIEW_WINDOW_PREPARE','PRIVATE_REVIEW_SUBMIT','REVIEW_APPEAL_SUBMIT');
DELETE FROM active_memberships WHERE team_id=$TeamId;
DELETE FROM team_memberships WHERE team_id=$TeamId;
DELETE FROM team_revisions WHERE team_id=$TeamId;
DELETE FROM teams WHERE id=$TeamId;
UPDATE competition_scopes SET current_revision_id=NULL,approved_revision_id=NULL WHERE id=@scope;
DELETE FROM competition_revisions WHERE scope_id=@scope;
DELETE FROM competition_scopes WHERE id=@scope;
DELETE FROM competition_events WHERE id=@event;
DELETE FROM competition_series WHERE id=@series;
COMMIT;
SELECT COUNT(*) FROM teams WHERE id=$TeamId;
"@
 $result=@($sql | & (Join-Path $cfg.mysqlBin 'mysql.exe') @arguments)
 if($LASTEXITCODE -ne 0 -or $result[-1] -ne '0'){throw '合成团队清理失败'}
 @{synthetic=$true;cleaned=$true}|ConvertTo-Json -Compress
}finally{$env:MYSQL_PWD=$saved}
