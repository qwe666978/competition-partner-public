package com.competitionpartner.modules.resume.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.EvidenceAccessDtos.*;
import com.competitionpartner.modules.resume.mapper.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class EvidenceAccessService {
 private final EvidenceAccessMapper tasks;private final EvidenceReviewMapper reviews;private final ExperienceMapper versions;private final ExperienceAwardMapper awards;private final EvidenceMapper files;private final EvidenceTaskAuthorization authorization;private final PrivateEvidenceStore store;private final Clock clock;
 public EvidenceAccessService(EvidenceAccessMapper tasks,EvidenceReviewMapper reviews,ExperienceMapper versions,ExperienceAwardMapper awards,EvidenceMapper files,EvidenceTaskAuthorization authorization,PrivateEvidenceStore store,Clock clock){this.tasks=tasks;this.reviews=reviews;this.versions=versions;this.awards=awards;this.files=files;this.authorization=authorization;this.store=store;this.clock=clock;}
 private void role(long actor){authorization.role(actor);}
 private EvidenceAccessMapper.Locked lock(long actor,String id){
  var row=authorization.lock(actor,id);
  if(!"PENDING".equals(row.status()))throw missing();return row;
 }
 private EvidenceAccessMapper.Locked grant(long actor,String id){var row=lock(actor,id);if(!Objects.equals(row.reviewerId(),actor))throw missing();return row;}
 private Task task(EvidenceAccessMapper.Locked r){return new Task(r.id(),r.contentVersion(),r.awardId()==null?"EXPERIENCE":"AWARD",r.version(),r.consentedAt(),r.reviewerId()!=null);}
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public Page list(long actor,String scope,int page,int size){role(actor);if(!"UNCLAIMED".equals(scope)&&!"MINE".equals(scope)||page<1||page>1000000||size<1||size>50)throw invalid();boolean mine="MINE".equals(scope);return new Page(tasks.list(actor,mine,size,(long)(page-1)*size),tasks.count(actor,mine),page,size);}
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Receipt claim(long actor,String id,String key,Claim input){
  var row=lock(actor,id);if(input==null||input.expectedRequestVersion()==null||input.expectedRequestVersion()<1||input.expectedRequestVersion()>=9007199254740991L||key==null||!key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
  String hash=PrivateEvidenceStore.digest((id+":"+input.expectedRequestVersion()).getBytes(StandardCharsets.UTF_8));var prior=tasks.receipt(actor,key);
  if(prior!=null){if(!prior.requestHash().equals(hash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同领取请求");if(!Objects.equals(row.reviewerId(),actor))throw missing();return new Receipt(id,prior.resultVersion(),prior.recordedAt());}
  if(row.reviewerId()!=null||row.version()!=input.expectedRequestVersion())throw new ApiException(HttpStatus.CONFLICT,"EVIDENCE_REVIEW_CHANGED","任务已被领取或版本变化，请重新读取");
  var now=now();if(tasks.claim(id,actor,row.version(),now)!=1)throw new ApiException(HttpStatus.CONFLICT,"EVIDENCE_REVIEW_CHANGED","任务已变化");
  var result=new Receipt(id,row.version()+1,now);tasks.audit(id,actor,"CLAIM",null,now);tasks.remember(actor,key,hash,result);return result;
 }
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Detail read(long actor,String id){
  var row=grant(actor,id);var content=versions.readVersion(row.ownerId(),row.experienceId(),row.contentVersion());if(content==null)throw missing();
  var award=row.awardId()==null?null:awards.read(row.experienceId(),row.contentVersion()).stream().filter(a->a.awardId().equals(row.awardId())).findFirst().orElseThrow(EvidenceAccessService::missing);
  var projection=new Content(content.title(),content.categoryCode(),award==null?content.roleText():null,award==null?content.resultText():null,award==null?content.startDate():null,award==null?content.endDate():null);
  var selected=reviews.files(id);tasks.audit(id,actor,"DETAIL",null,now());return new Detail(task(row),projection,award,selected);
 }
 public record Download(String mediaType,byte[] bytes){}
 @Transactional(isolation=Isolation.READ_COMMITTED,rollbackFor=Exception.class)
 public Download download(long actor,String id,String file)throws IOException{
  var row=grant(actor,id);uuid(file);if(reviews.files(id).stream().noneMatch(f->f.fileId().equals(file)))throw missing();
  var f=files.find(row.experienceId(),row.contentVersion(),file);if(f==null||!Objects.equals(f.awardId(),row.awardId()))throw missing();
  byte[] bytes=store.read(file,f.byteSize(),f.sha256());tasks.audit(id,actor,"DOWNLOAD",file,now());return new Download(f.mediaType(),bytes);
 }
 private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
 private static void uuid(String id){if(id==null||!id.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"))throw invalid();}
 private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"EVIDENCE_REVIEW_INVALID","请核对任务、版本、操作键或分页参数");}
 private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"EVIDENCE_REVIEW_UNAVAILABLE","未找到当前可访问的审核任务或材料");}
}
