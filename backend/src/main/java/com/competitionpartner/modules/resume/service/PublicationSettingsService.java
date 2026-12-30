package com.competitionpartner.modules.resume.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.PublicationSettingsDtos.*;
import com.competitionpartner.modules.resume.mapper.*;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class PublicationSettingsService {
 private static final String POLICY_VERSION = "RESUME_PUBLICATION_V1";
 private static final long MAX_SAFE_VERSION = 9007199254740991L;
 private final ExperienceService experiences;
 private final PublicationSettingsMapper settings;
 private final UserBlockMapper users;
 private final PublicationContentProjector projector;
 private final Clock clock;

 public PublicationSettingsService(ExperienceService experiences, PublicationSettingsMapper settings,
   UserBlockMapper users, PublicationContentProjector projector, Clock clock) {
  this.experiences = experiences;
  this.settings = settings;
  this.users = users;
  this.projector = projector;
  this.clock = clock;
 }
 public static int validate(Save input,String key){
  if (input == null || input.expectedVersion() == null || input.expectedVersion() < 0
    || input.expectedVersion() >= MAX_SAFE_VERSION || input.expectedContentVersion() == null
    || input.expectedContentVersion() < 1 || input.expectedContentVersion() > MAX_SAFE_VERSION
    || input.enabled() == null || input.consentAccepted() == null
    || !POLICY_VERSION.equals(input.policyVersion()) || key == null
    || !key.matches("[A-Za-z0-9_-]{16,100}") || input.fields() == null
    || input.fields().size() > Field.values().length) {
   throw invalid();
  }
  if (input.enabled() && !input.consentAccepted()) throw invalid();
  // Five stable bits encode optional fields; repeated selections are invalid.
  int mask = 0;
  for (var field : input.fields()) {
   if (field == null || (mask & (1 << field.ordinal())) != 0) throw invalid();
   mask |= 1 << field.ordinal();
  }
  return mask;
 }
 private static List<Field> fields(int mask){return Arrays.stream(Field.values()).filter(f->(mask&(1<<f.ordinal()))!=0).toList();}
 private Settings view(PublicationSettingsMapper.Stored s,long current,String age){
  if(s==null)return new Settings(0,null,false,List.of(),"DISABLED",false);
  String state;
  if (!s.enabled()) state = "DISABLED";
  else if (s.contentVersion() != current) state = "STALE";
  else if (!"ADULT".equals(age)) state = "AGE_RESTRICTED";
  else state = "PREPARED";
  // PREPARED is owner-private intent. This increment never makes content public.
  return new Settings(s.version(),s.contentVersion(),s.enabled(),fields(s.fieldMask()),state,false);
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public Settings read(long actor,String id){var current=experiences.read(actor,id);return view(settings.read(id),current.version(),settings.age(actor));}
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Receipt save(long actor,String id,String key,Save input){
  experiences.read(actor,id);
  int mask=validate(input,key);
  // Serialize with all existing experience, award and association writers.
  var user=users.lockUser(actor);
  if(user==null||!"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
  var current=experiences.read(actor,id);
  String command = input.expectedVersion()+":"+input.expectedContentVersion()+":"
    +input.enabled()+":"+mask+":"+input.consentAccepted()+":"+input.policyVersion();
  String hash=PrivateEvidenceStore.digest(command.getBytes(StandardCharsets.UTF_8));
  var prior=settings.receipt(id,key);
  if (prior != null) {
   if (!hash.equals(prior.requestHash())) {
    throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于其他发布设置");
   }
   // Return the old receipt without restoring any historical setting.
   return new Receipt(prior.version(),prior.contentVersion(),prior.enabled(),prior.recordedAt());
  }
  if(input.enabled()&&!"ADULT".equals(user.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前仅成年人可准备公开授权，仍可关闭已有设置");
  var before=settings.read(id);
  long version=before==null?0:before.version();
  if(version!=input.expectedVersion()||current.version()!=input.expectedContentVersion())throw new ApiException(HttpStatus.CONFLICT,"PUBLICATION_SETTINGS_CHANGED","经历或发布设置已变化，请重新读取");
  var next=new PublicationSettingsMapper.Stored(version+1,current.version(),input.enabled(),mask);
  var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
  settings.save(id,actor,next,now);
  settings.remember(id,key,hash,next,now);
  return new Receipt(next.version(),next.contentVersion(),next.enabled(),now);
 }
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public Preview preview(long actor,String id){
  var c=experiences.read(actor,id);
  var s=view(settings.read(id),c.version(),settings.age(actor));
  if(!"PREPARED".equals(s.state()))return new Preview(s,null);
  int mask=s.fields().stream().mapToInt(f -> 1 << f.ordinal()).reduce(0,(a,b) -> a|b);
  return new Preview(s,projector.project(c,mask));
 }
 private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"PUBLICATION_SETTINGS_INVALID","请核对版本、字段选择、策略和明确确认");}
}
