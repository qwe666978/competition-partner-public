#Requires -Version 7.0
param(
 [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$OwnerId,
 [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$PartnerId,
 [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$TeamId,
 [switch]$Reverse
)
. "$PSScriptRoot/review-fixture-db.ps1"
if($OwnerId -eq $PartnerId){throw '合成双方必须不同'}
$guard="SELECT COUNT(*) FROM teams t JOIN team_revisions r ON r.team_id=t.id JOIN review_cooperation_windows w ON w.team_id=t.id WHERE t.id=$TeamId AND t.captain_id=$OwnerId AND r.name='合成窗口团队（非真实）' AND w.user_low_id=LEAST($OwnerId,$PartnerId) AND w.user_high_id=GREATEST($OwnerId,$PartnerId) AND UTC_TIMESTAMP(6)>=w.opens_at AND UTC_TIMESTAMP(6)<w.closes_at AND (SELECT COUNT(*) FROM users WHERE id IN ($OwnerId,$PartnerId) AND status='ACTIVE' AND age_band='ADULT' AND email_normalized LIKE 'window-pages-%@example.test')=2;"
$allowed=@(Invoke-ReviewFixtureSql -Sql $guard)
if($allowed[-1] -ne '1'){throw '仅允许明确标记、固定窗口开放的两个本地合成用户'}
$actor=if($Reverse){$PartnerId}else{$OwnerId};$target=if($Reverse){$OwnerId}else{$PartnerId}
$sql=@"
START TRANSACTION;
INSERT INTO collaboration_reviews(team_id,reviewer_id,reviewee_id,user_low_id,user_high_id,policy_version,submitted_at) VALUES($TeamId,$actor,$target,LEAST($OwnerId,$PartnerId),GREATEST($OwnerId,$PartnerId),'P10_V1',UTC_TIMESTAMP(6));
INSERT INTO review_scores VALUES($TeamId,$actor,$target,'COMPLETION',3),($TeamId,$actor,$target,'COMMUNICATION',3),($TeamId,$actor,$target,'PUNCTUALITY',3),($TeamId,$actor,$target,'COLLABORATION',3),($TeamId,$actor,$target,'RESPONSIBILITY',3);
COMMIT;
"@
Invoke-ReviewFixtureSql -Sql $sql
'{"synthetic":true}'
