package com.competitionpartner.modules.team.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.RecruitmentDtos.*;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class RecruitmentService {
 private final TeamService teams;private final TeamMapper mapper;private final RecruitmentMapper drafts;private final TeamCompetitionAccess competitions;private final NotificationService notifications;private final Clock clock;
 private final RecruitmentRevisionMapper revisions;
 private final PositionDraftService positions;
 private final ObjectMapper json=new ObjectMapper();
 private final jakarta.validation.Validator validator;
 public RecruitmentService(TeamService teams,TeamMapper mapper,RecruitmentMapper drafts,TeamCompetitionAccess competitions,NotificationService notifications,Clock clock,jakarta.validation.Validator validator,RecruitmentRevisionMapper revisions,PositionDraftService positions){this.positions=positions;this.revisions=revisions;this.validator=validator;this.teams=teams;this.mapper=mapper;this.drafts=drafts;this.competitions=competitions;this.notifications=notifications;this.clock=clock;}
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public Draft read(long actor,long id){var team=teams.detail(actor,id);var s=drafts.settings(id);if(s==null)s=new RecruitmentMapper.Settings(null,null,null);return new Draft(team,s.cooperationMode(),s.cityText(),s.captainPositionCode(),items(drafts.positions(id)),items(drafts.omittedPositions(id)));}
 private List<Item> items(List<RecruitmentMapper.PositionRow> rows){return rows.stream().map(p->new Item(Long.toString(p.id()),p.code(),p.title(),p.targetCount(),p.memberCount(),p.requirementsText(),drafts.skills(p.id()))).toList();}
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public TeamDtos.Receipt save(long actor,long id,String key,Save input){
  var known=teams.detail(actor,id);competitions.lock(Long.parseLong(known.scopeId()));if(mapper.lockUser(actor)==null)missing();var row=mapper.lock(actor,id);if(row==null)missing();
  if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))bad("请提供合法操作标识");
  var content=input.content();String city=optional(input.cityText());
  var p=new Save(input.expectedVersion(),new TeamDtos.Create(content.expectedCompetitionRevisionId(),content.name().strip(),content.goal().strip(),content.capacity(),content.recruitmentDeadline().truncatedTo(ChronoUnit.MICROS),content.eligibilityAcknowledged()),input.cooperationMode(),city,input.captainPositionCode(),input.positions().stream().map(x->new Position(x.code(),x.title().strip(),x.targetCount(),optional(x.requirementsText()),x.skills())).toList(),input.omittedPositionCodes()==null?List.of():input.omittedPositionCodes().stream().sorted().toList());
  String hash=hash(p);var previous=mapper.replay(actor,"TEAM_DRAFT_SAVE",id,key);if(previous!=null){if(!hash.equals(previous.requestHash))conflict("同键不同内容");return json.readValue(previous.responseJson,TeamDtos.Receipt.class);}
  var locked=teams.detail(actor,id);
  if(!"ACTIVE".equals(row.lifecycle) || row.version!=p.expectedVersion() || locked.memberCount()<1 || !"DRAFT".equals(locked.reviewStatus()))conflict("团队状态或版本已变化");
  if(p.content().capacity()<locked.memberCount())conflict("草稿总人数不能低于现有有效成员数");
  Set<String> codes=validate(p,id,row.scopeId,row.sourceRevisionId());
  if(revisions.hasBaseline(id)>0 && !Objects.equals(drafts.settings(id).captainPositionCode(),p.captainPositionCode()))conflict("修订不能调整现有队长岗位，请保留原分配");
  if(drafts.save(id,p)!=1)conflict("草稿不可编辑");
  positions.update(id,actor,row.version+1,p,codes,clock.instant().truncatedTo(ChronoUnit.MICROS));
  long captain=drafts.positions(id).stream().filter(x->x.code().equals(p.captainPositionCode())).findFirst().orElseThrow().id();
  if(drafts.captain(id,actor,captain)!=1 || drafts.version(id,row.version)!=1)conflict("成员或团队版本已变化");
  if(drafts.memberProblems(id)!=0)conflict("岗位目标不能低于有效成员占用，现有成员岗位必须保留");
  drafts.event(id,row.version+1,actor);notifications.publishTeamDraft(actor,row.scopeId,row.sourceRevisionId(),id,row.version+1);
  var receipt=new TeamDtos.Receipt(Long.toString(id),row.version+1,"ACTIVE");mapper.remember(actor,"TEAM_DRAFT_SAVE",id,key,hash,json.writeValueAsString(receipt));return receipt;
 }
 @Transactional(propagation=Propagation.MANDATORY)
 public Draft requireSubmission(long actor,long id,long version,boolean acknowledged){
  var d=read(actor,id);if(!"ACTIVE".equals(d.team().lifecycle()) || d.team().version()!=version || !"DRAFT".equals(d.team().reviewStatus()) || d.team().memberCount()<1 || d.team().memberCount()>d.team().capacity())conflict("当前团队、版本或成员岗位不能提交");
  var t=d.team();var p=new Save(version,new TeamDtos.Create(Long.parseLong(t.competitionRevisionId()),t.name(),t.goal(),t.capacity(),t.recruitmentDeadline(),acknowledged),d.cooperationMode(),d.cityText(),d.captainPositionCode(),d.positions().stream().map(x->new Position(x.code(),x.title(),x.targetCount(),x.requirementsText(),x.skills())).toList(),List.of());
  validate(p,id,Long.parseLong(t.scopeId()),Long.parseLong(t.competitionRevisionId()));if(drafts.memberProblems(id)!=0)conflict("现有成员或岗位占用不能提交");return d;
 }
 private Set<String> validate(Save p,long team,long scope,long sourceRevision){
  if(!validator.validate(p).isEmpty())bad("请补齐合作方式、岗位、技能及资格确认");
  var rules=competitions.requireCreation(scope,p.content().expectedCompetitionRevisionId(),clock.instant());
  if(rules.revision()!=sourceRevision)conflict("赛事已改版，当前草稿需先完成后续版本迁移流程");
  if(p.content().name().isBlank() || p.content().goal().isBlank() || !Boolean.TRUE.equals(p.content().eligibilityAcknowledged()) || (!"ONLINE".equals(p.cooperationMode()) && (p.cityText()==null || p.cityText().isBlank())))bad("请补齐资料、粗粒度城市和资格确认");
  if(p.content().capacity()<rules.minimum() || p.content().capacity()>rules.maximum() || !p.content().recruitmentDeadline().isAfter(clock.instant()) || p.content().recruitmentDeadline().isAfter(rules.closesAt()))bad("人数或截止不符合赛事规则");
  Set<String> codes=new HashSet<>();int total=0;for(var position:p.positions()){
   if(drafts.retiredCode(team,position.code())!=0)bad("岗位编码已正式退役，请使用新编码");
   if(!codes.add(position.code()) || position.title().isBlank())bad("岗位编码重复或标题为空");total+=position.targetCount();Set<Long> skillIds=new HashSet<>();
   for(var skill:position.skills())if(!skillIds.add(skill.skillId()) || drafts.enabledSkill(skill.skillId())!=1)bad("技能重复、停用或不存在");
  }
  if(total!=p.content().capacity() || !codes.contains(p.captainPositionCode()))bad("岗位目标人数总和必须等于容量，且须选择队长主岗位");
  return codes;
 }
 private String hash(Object p){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(p).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
 private static String optional(String value){return value==null || value.isBlank()?null:value.strip();}
 private static void bad(String text){throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR",text);}
 private static void conflict(String text){throw new ApiException(HttpStatus.CONFLICT,"TEAM_DRAFT_CONFLICT",text);}
 private static void missing(){throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到团队");}
}
