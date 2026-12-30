package com.competitionpartner.modules.review.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.review.dto.ReviewAppealDecisionDtos;
import com.competitionpartner.modules.review.dto.ReviewAppealDecisionDtos.*;
import com.competitionpartner.modules.review.mapper.*;
import com.competitionpartner.modules.user.service.AccountService;
import com.competitionpartner.modules.notification.service.NotificationService;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;
@Service
public class ReviewAppealDecisionService {
 private final ReviewAppealDecisionMapper decisions;private final ReviewAppealAccessMapper tasks;
 private final ReviewAppealAccessService access;private final AccountService accounts;private final Clock clock;
 private final boolean enabled;private final ObjectMapper json=new ObjectMapper();private final NotificationService notifications;
 public ReviewAppealDecisionService(ReviewAppealDecisionMapper decisions,ReviewAppealAccessMapper tasks,ReviewAppealAccessService access,AccountService accounts,Clock clock,NotificationService notifications,
  @Value("${app.private-reviews.enabled:false}") boolean p,@Value("${app.review-score-sharing.enabled:false}") boolean s,
  @Value("${app.review-disclosure.enabled:false}") boolean d,@Value("${app.review-appeals.enabled:false}") boolean a,
  @Value("${app.review-appeal-access.enabled:false}") boolean x,@Value("${app.review-appeal-decisions.enabled:false}") boolean e){
  this.decisions=decisions;this.tasks=tasks;this.access=access;this.accounts=accounts;this.clock=clock;this.notifications=notifications;enabled=p&&s&&d&&a&&x&&e;
 }
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Receipt decide(long actor,String id,String key,Submit input){
  available();validate(input);if(key==null||!key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
  var source=access.lockDecisionAssignment(actor,id);
  String hash=hash(id+":"+json.writeValueAsString(input));var prior=decisions.replay(actor,key);var existing=decisions.read(id);
  if(prior!=null){if(!id.equals(prior.appealId())||!hash.equals(prior.requestHash()))throw conflict("IDEMPOTENCY_CONFLICT");if(existing==null)throw new IllegalStateException("Missing decision receipt source");return receipt(id,existing);}
  if(existing!=null)throw conflict("APPEAL_CLOSED");
  var grant=tasks.setting(id);if(grant==null||!grant.allowReview())throw missing();
  var at=clock.instant().truncatedTo(ChronoUnit.MICROS);
  decisions.insert(id,actor,input.outcome(),input.explanation(),at);decisions.audit(id,actor,at);
  notifications.publishReviewAppealDecision(id,source.authorId(),source.ownerId());
  decisions.remember(actor,key,id,hash);
  return new Receipt(id,ReviewAppealDecisionDtos.POLICY,input.outcome(),at);
 }
 @Transactional(readOnly=true,isolation=Isolation.READ_COMMITTED)
 public View result(long actor,long team,long other,boolean recipient){
  available();accounts.me(actor);if(actor==other)throw invalid();
  var row=tasks.own(team,recipient?other:actor,recipient?actor:other);
  if(row==null)throw missing();var result=decisions.effective(row.id());if(result==null)throw missing();return result;
 }
 private Receipt receipt(String id,View v){return new Receipt(id,ReviewAppealDecisionDtos.POLICY,v.outcome(),v.decidedAt());}
 public static void validate(Submit v){
  if(v==null||!ReviewAppealDecisionDtos.POLICY.equals(v.policyVersion())||!Boolean.TRUE.equals(v.confirmed())||v.outcome()==null||!Set.of("KEEP_RULES","HIDE_RECEIVED").contains(v.outcome())||v.explanation()==null||v.explanation().isBlank()||v.explanation().codePointCount(0,v.explanation().length())>1000)throw invalid();
  for(int i=0;i<v.explanation().length();i++){char c=v.explanation().charAt(i);if(Character.isHighSurrogate(c)){if(++i>=v.explanation().length()||!Character.isLowSurrogate(v.explanation().charAt(i)))throw invalid();}else if(Character.isLowSurrogate(c))throw invalid();}
 }
 private void available(){if(!enabled)throw missing();}
 private static String hash(String s){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
 private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请明确确认结案结果与1～1000字双方可见说明");}
 private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"APPEAL_DECISION_UNAVAILABLE","未找到当前可访问的申诉结案信息");}
 private static ApiException conflict(String code){return new ApiException(HttpStatus.CONFLICT,code,"结案或操作键状态已变化，请核对原请求");}
}
