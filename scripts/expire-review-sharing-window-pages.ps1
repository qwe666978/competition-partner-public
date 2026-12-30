#Requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$OwnerId,
    [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$PartnerId,
    [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$TeamId
)
. "$PSScriptRoot/review-fixture-db.ps1"
if([long]$OwnerId -eq [long]$PartnerId){throw '合成双方必须不同'}
$null=[long]$TeamId
# This modifies only a fresh, explicitly synthetic fixture owned by these test accounts.
# Real production windows remain immutable; it is not an application operation.
$sql=@"
START TRANSACTION;
UPDATE review_cooperation_windows w
JOIN teams t ON t.id=w.team_id AND t.captain_id=$OwnerId
JOIN users a ON a.id=$OwnerId AND a.status='ACTIVE' AND a.age_band='ADULT' AND a.email_normalized LIKE 'window-pages-sharing-%@example.test'
JOIN users b ON b.id=$PartnerId AND b.status='ACTIVE' AND b.age_band='ADULT' AND b.email_normalized LIKE 'window-pages-sharing-%@example.test'
SET w.threshold_reached_at=w.threshold_reached_at-INTERVAL 60 DAY,
 w.termination_at=w.termination_at-INTERVAL 60 DAY,w.opens_at=w.opens_at-INTERVAL 60 DAY,w.closes_at=w.closes_at-INTERVAL 60 DAY
WHERE w.team_id=$TeamId AND w.user_low_id=LEAST($OwnerId,$PartnerId) AND w.user_high_id=GREATEST($OwnerId,$PartnerId)
 AND w.opens_at<=UTC_TIMESTAMP(6) AND w.closes_at>UTC_TIMESTAMP(6)
 AND EXISTS(SELECT 1 FROM team_revisions tr WHERE tr.team_id=t.id AND tr.name='合成窗口团队（非真实）' AND tr.goal='合成测试')
 AND (SELECT COUNT(*) FROM collaboration_reviews r WHERE r.team_id=t.id)=1
 AND EXISTS(SELECT 1 FROM collaboration_reviews r WHERE r.team_id=t.id AND r.reviewer_id=$OwnerId AND r.reviewee_id=$PartnerId)
 AND NOT EXISTS(SELECT 1 FROM review_score_sharing g WHERE g.team_id=t.id);
SELECT ROW_COUNT();
COMMIT;
"@
$result=@(Invoke-ReviewFixtureSql -Sql $sql)
if(!$result.Count -or $result[-1] -ne '1'){throw '只允许未授权且单边已提交的明确合成窗口，未执行截止前置'}
[ordered]@{synthetic=$true;teamId=$TeamId;expired=$true}|ConvertTo-Json -Compress
