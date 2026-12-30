package com.competitionpartner.modules.team.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.RecruitmentSubmissionDtos.*;
import com.competitionpartner.modules.team.dto.TeamMatchingDtos.Tags;
import com.competitionpartner.modules.team.domain.RecruitmentSubmissionRow;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;
@Service
public class RecruitmentSubmissionService {
 private final TeamService teams;private final TeamMapper mapper;private final RecruitmentMapper drafts;private final RecruitmentSubmissionMapper submissions;
 private final RecruitmentService recruitment;private final TeamCompetitionAccess competitions;private final NotificationService notifications;private final Clock clock;
 private final RecruitmentRevisionMapper revisions;
 private final TeamMatchingTagsMapper matchingTags;
 private final TeamScheduleMapper schedules;
 private final PositionTimeMapper positionTimes;
 private final PositionCooperationMapper positionCooperation;
 private final PositionExperienceMapper positionExperience;
 private final PositionLocationRules locationRules;private final TeamSportRules sportRules;private final TeamSportMapper sports;private final TeamGameRules gameRules;private final TeamGameMapper games;
 private final EsportsJobRules esportsJobs;
 private final TeamGameRegionRules regionRules;private final TeamGameRegionMapper regions;
 private final TeamGamePlatformRules platformRules;private final TeamGamePlatformMapper platforms;
 private final ObjectMapper json=new ObjectMapper();
 public RecruitmentSubmissionService(TeamService teams,TeamMapper mapper,RecruitmentMapper drafts,RecruitmentSubmissionMapper submissions,
     RecruitmentService recruitment,TeamCompetitionAccess competitions,NotificationService notifications,Clock clock,
     RecruitmentRevisionMapper revisions,TeamMatchingTagsMapper matchingTags,TeamScheduleMapper schedules,PositionTimeMapper positionTimes,PositionCooperationMapper positionCooperation,PositionLocationRules locationRules,PositionExperienceMapper positionExperience,TeamSportRules sportRules,TeamSportMapper sports,TeamGameRules gameRules,TeamGameMapper games,TeamGamePlatformRules platformRules,TeamGamePlatformMapper platforms,TeamGameRegionRules regionRules,TeamGameRegionMapper regions,EsportsJobRules esportsJobs){
  this.esportsJobs=esportsJobs;
  this.regionRules=regionRules;this.regions=regions;this.platformRules=platformRules;this.platforms=platforms;this.gameRules=gameRules;this.games=games;this.sportRules=sportRules;this.sports=sports;this.positionExperience=positionExperience;this.locationRules=locationRules;this.positionCooperation=positionCooperation;this.positionTimes=positionTimes;this.schedules=schedules;this.matchingTags=matchingTags;this.revisions=revisions;this.teams=teams;this.mapper=mapper;this.drafts=drafts;
  this.submissions=submissions;this.recruitment=recruitment;this.competitions=competitions;this.notifications=notifications;this.clock=clock;
 }
 @Transactional(readOnly=true)
 public Page list(long actor,long team,int page,int size){teams.detail(actor,team);if(page<1 || size<1 || size>50)bad("页码从1开始，每页1至50条");return new Page(submissions.list(team,size,((long)page-1)*size).stream().map(r->new Item(r.id.toString(),r.submittedVersion,r.state,r.createdAt,r.closedAt)).toList(),page,size,submissions.count(team));}
 @Transactional(readOnly=true)
 public Snapshot detail(long actor,long team,long id){teams.detail(actor,team);var r=submissions.read(team,id);if(r==null)missing();return snapshot(r);}
 /** Internal mapping only; both callers authorize access before assembling the immutable content. */
 Snapshot snapshot(RecruitmentSubmissionRow r){
  var positions=submissions.positions(r.id).stream()
      .map(p->new Position(Long.toString(p.positionId()),p.code(),p.title(),p.targetCount(),p.requirementsText(),submissions.skills(r.id,p.positionId()),PositionTimeValidation.orUnknown(positionTimes.submitted(r.id,p.positionId())),PositionCooperationValidation.orUnknown(positionCooperation.submitted(r.id,p.positionId())),locationRules.submitted(r.id,p.positionId()),PositionExperienceValidation.orUnknown(positionExperience.submitted(r.id,p.positionId())),sportRules.submittedPosition(r.id,p.positionId()),sportRules.submittedLevel(r.id,p.positionId()),esportsJobs.submitted(r.id,p.positionId()))).toList();
  var matching=new Tags(matchingTags.submitted(r.id,"GOAL"),matchingTags.submitted(r.id,"COOPERATION"));
  return new Snapshot(r.id.toString(),Long.toString(r.teamId),Long.toString(r.scopeId),Long.toString(r.competitionRevisionId),
      r.submittedVersion,r.state,r.name,r.goal,r.capacity,r.recruitmentDeadline,r.cooperationMode,r.cityText,r.captainPositionCode,
      r.createdAt,r.closedAt,r.closeReason,positions,matching,new com.competitionpartner.modules.team.dto.TeamScheduleDtos.Schedule(schedules.submittedZone(r.id),schedules.submittedSlots(r.id)),sportRules.submitted(r.id),sportRules.submittedVenues(r.id),gameRules.submitted(r.id),platformRules.submitted(r.id),regionRules.submitted(r.id));
 }
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Receipt submit(long actor,long team,String key,Submit input){
  lock(actor,team);var old=replay(actor,"TEAM_RECRUITMENT_SUBMIT",team,key,input);if(old!=null)return old;
  var d=recruitment.requireSubmission(actor,team,input.expectedVersion(),input.eligibilityAcknowledged());
  if(submissions.pending(team)!=null)conflict();
  var source=competitions.requireCreation(Long.parseLong(d.team().scopeId()),Long.parseLong(d.team().competitionRevisionId()),clock.instant());locationRules.requireDraft(team,source.categoryCode());sportRules.requireDraft(team,source.categoryCode());gameRules.requireDraft(team,source.categoryCode());platformRules.requireDraft(team,source.categoryCode());regionRules.requireDraft(team,source.categoryCode());
  if(!PositionExperienceValidation.supports(source.categoryCode()) && positionExperience.positions(team).stream().anyMatch(p->p.mode()!=com.competitionpartner.modules.team.dto.PositionExperienceDtos.Mode.UNKNOWN))throw PositionExperienceValidation.invalid();
  var r=new RecruitmentSubmissionRow();r.submittedBy=actor;r.teamId=team;r.scopeId=Long.parseLong(d.team().scopeId());r.competitionRevisionId=Long.parseLong(d.team().competitionRevisionId());r.submittedVersion=d.team().version()+1;r.name=d.team().name();r.goal=d.team().goal();r.capacity=d.team().capacity();r.recruitmentDeadline=d.team().recruitmentDeadline();r.cooperationMode=d.cooperationMode();r.cityText=d.cityText();r.captainPositionCode=d.captainPositionCode();r.createdAt=now();
  submissions.insert(r);submissions.copyPositions(r.id,team);submissions.copySkills(r.id,team);matchingTags.copy(r.id,team);schedules.copyZone(r.id,team);schedules.copySlots(r.id,team);positionTimes.copy(r.id);positionCooperation.copy(r.id);locationRules.copy(r.id);positionExperience.copy(r.id);sports.copy(r.id,team);sportRules.copyPositions(r.id);sportRules.copyVenues(r.id,team);games.copy(r.id,team);platforms.copy(r.id,team);regions.copy(r.id,team);
  if("ESPORTS".equals(source.categoryCode())) esportsJobs.freeze(team,r.id);
  if(revisions.pauseForReview(team,d.team().version())!=1)conflict();notifications.publishTeamSubmission(actor,r.scopeId,r.competitionRevisionId,team,r.id,"PENDING");
  return remember(actor,"TEAM_RECRUITMENT_SUBMIT",team,key,input,new Receipt(r.id.toString(),Long.toString(team),r.submittedVersion,"PENDING"));
 }
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Receipt withdraw(long actor,long team,long id,String key,Withdraw input){
  lock(actor,team);var request=new Withdraw(input.expectedVersion(),input.reason().strip());var old=replay(actor,"TEAM_RECRUITMENT_WITHDRAW",id,key,request);if(old!=null){if(!old.teamId().equals(Long.toString(team)))missing();return old;}
  var current=teams.detail(actor,team);var row=submissions.read(team,id);if(row==null)missing();
  if(!"ACTIVE".equals(current.lifecycle()) || current.version()!=input.expectedVersion() || !"PENDING".equals(row.state))conflict();if(request.reason().isBlank())bad("请填写撤回理由");
  if(submissions.close(team,id,"WITHDRAWN",actor,request.reason(),now())!=1 || drafts.version(team,current.version())!=1)conflict();
  notifications.publishTeamSubmission(actor,row.scopeId,row.competitionRevisionId,team,id,"WITHDRAWN");return remember(actor,"TEAM_RECRUITMENT_WITHDRAW",id,key,request,new Receipt(Long.toString(id),Long.toString(team),current.version()+1,"WITHDRAWN"));
 }
 private void lock(long actor,long team){var d=teams.detail(actor,team);competitions.lock(Long.parseLong(d.scopeId()));if(mapper.lockUser(actor)==null || mapper.lock(actor,team)==null)missing();}
 private Receipt replay(long actor,String operation,long target,String key,Object body){if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))bad("请提供合法操作标识");var old=mapper.replay(actor,operation,target,key);if(old==null)return null;if(!hash(body).equals(old.requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同键不能用于不同请求");return json.readValue(old.responseJson,Receipt.class);}
 private Receipt remember(long actor,String operation,long target,String key,Object body,Receipt receipt){mapper.remember(actor,operation,target,key,hash(body),json.writeValueAsString(receipt));return receipt;}
 private String hash(Object body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
 private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
 private static void bad(String message){throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR",message);}
 private static void conflict(){throw new ApiException(HttpStatus.CONFLICT,"RECRUITMENT_SUBMISSION_CONFLICT","提交或团队版本已变化，请重新读取");}
 private static void missing(){throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到该提交");}
}
