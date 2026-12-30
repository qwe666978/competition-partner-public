#Requires -Version 7.0
[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$OwnerId,
    [Parameter(Mandatory)][ValidatePattern('^[1-9][0-9]{0,18}$')][string]$PartnerId,
    [ValidateSet('Ready','Cooling','Expired','Insufficient','Ongoing','Historical','NoOverlap')][string]$Mode='Ready'
)
. "$PSScriptRoot/common.ps1"
# Only isolated test database and visibly synthetic appeal-browser accounts.
if([long]$OwnerId -eq [long]$PartnerId){throw '合成双方必须不同'}
$cfg=Get-LocalConfig;$saved=$env:MYSQL_PWD
try {
    $env:MYSQL_PWD=$cfg.appPassword
    $arguments=@('--no-defaults','--host=127.0.0.1','--port=13306','--user=cp_app','--database=competition_partner_test','-N','-B','--default-character-set=utf8mb4')
    $checkSql="SELECT COUNT(*) FROM users WHERE id IN ($OwnerId,$PartnerId) AND status='ACTIVE' AND age_band='ADULT' AND email_normalized LIKE 'appeal-browser-%@example.test';"
    $allowed=@(& (Join-Path $cfg.mysqlBin 'mysql.exe') @arguments "--execute=$checkSql")
    if($LASTEXITCODE -ne 0 -or $allowed[-1] -ne '2'){throw '只允许明确标记的本地合成账号，不接受真实用户'}
    $days=if($Mode -eq 'Expired'){50}elseif($Mode -eq 'Insufficient'){2}else{12}
    $end=if($Mode -eq 'Ongoing'){'NULL'}elseif($Mode -eq 'Expired'){'UTC_TIMESTAMP(6)-INTERVAL 35 DAY'}elseif($Mode -in 'Cooling','Insufficient'){'UTC_TIMESTAMP(6)-INTERVAL 1 DAY'}else{'UTC_TIMESTAMP(6)-INTERVAL 3 DAY'}
    $tag=[guid]::NewGuid().ToString('N')
    $partnerStart=if($Mode -eq 'NoOverlap'){'UTC_TIMESTAMP(6)-INTERVAL 2 DAY'}else{"UTC_TIMESTAMP(6)-INTERVAL $days DAY"}
    $leave=if($Mode -in 'Historical','NoOverlap'){@"
UPDATE team_memberships SET left_at=UTC_TIMESTAMP(6)-INTERVAL 3 DAY,end_action='EXITED',end_reason='OTHER: 合成历史测试' WHERE id=@own;
DELETE FROM active_memberships WHERE membership_id=@own;
UPDATE teams SET captain_id=$PartnerId WHERE id=@team;
UPDATE team_memberships SET role_snapshot=IF(user_id=$OwnerId,'MEMBER','CAPTAIN') WHERE team_id=@team;
"@}else{''}
    $sql=@"
START TRANSACTION;
INSERT INTO competition_series(owner_user_id,name,organizer) VALUES($OwnerId,'合成窗口系列-$tag','合成非真实主办方');
SET @series=LAST_INSERT_ID();
INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name) VALUES(@series,$OwnerId,'synthetic','合成非真实届次');
SET @event=LAST_INSERT_ID();
INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,publication_status) VALUES(@event,$OwnerId,'MAIN','PUBLISHED');
SET @scope=LAST_INSERT_ID();
INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,entry_mode,min_members,max_members,location_mode,time_zone,review_status,ends_at) VALUES(@scope,$OwnerId,'合成合作窗口赛事（非真实）','TECHNOLOGY','TEAM',2,5,'ONLINE','UTC','APPROVED',$end);
SET @revision=LAST_INSERT_ID();
UPDATE competition_scopes SET current_revision_id=@revision,approved_revision_id=@revision WHERE id=@scope;
INSERT INTO teams(scope_id,captain_id,creation_revision_id,working_revision_id) VALUES(@scope,$OwnerId,@revision,@revision);
SET @team=LAST_INSERT_ID();
INSERT INTO team_revisions(team_id,name,goal,capacity,recruitment_deadline,eligibility_acknowledged) VALUES(@team,'合成窗口团队（非真实）','合成测试',3,UTC_TIMESTAMP(6)+INTERVAL 1 DAY,TRUE);
INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(@team,@scope,$OwnerId,'CAPTAIN',UTC_TIMESTAMP(6)-INTERVAL $days DAY);
SET @own=LAST_INSERT_ID();
INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(@team,@scope,$PartnerId,'MEMBER',$partnerStart);
INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) SELECT scope_id,user_id,team_id,id FROM team_memberships WHERE team_id=@team;
$leave
COMMIT;
SELECT CAST(@team AS CHAR),CAST(@own AS CHAR);
"@
    $result=@($sql | & (Join-Path $cfg.mysqlBin 'mysql.exe') @arguments)
    if($LASTEXITCODE -ne 0 -or !$result.Count -or $result[-1] -notmatch '^([1-9][0-9]*)\t([1-9][0-9]*)$'){throw '合成历史准备失败；不得宣称浏览器已验证'}
    [ordered]@{teamId=$Matches[1];membershipId=$Matches[2];mode=$Mode;synthetic=$true}|ConvertTo-Json -Compress
} finally {$env:MYSQL_PWD=$saved}
