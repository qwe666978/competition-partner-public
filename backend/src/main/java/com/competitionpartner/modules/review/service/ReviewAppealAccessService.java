package com.competitionpartner.modules.review.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.review.dto.ReviewAppealAccessDtos;
import com.competitionpartner.modules.review.dto.ReviewAppealAccessDtos.*;
import com.competitionpartner.modules.review.dto.PrivateReviewDtos.Scores;
import com.competitionpartner.modules.review.mapper.*;
import com.competitionpartner.modules.review.mapper.ReviewAppealAccessMapper.CaseRow;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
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
public class ReviewAppealAccessService {
    private final ReviewAppealAccessMapper tasks;
    private final CooperationWindowMapper windows;
    private final ReviewStorageMapper scores;
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final TeamCompetitionAccess competitions;
    private final Clock clock;
    private final boolean enabled;
    private final ObjectMapper json = new ObjectMapper();

    public ReviewAppealAccessService(ReviewAppealAccessMapper tasks,CooperationWindowMapper windows,
        ReviewStorageMapper scores,AccountService accounts,UserBlockMapper users,TeamCompetitionAccess competitions,Clock clock,
        @Value("${app.private-reviews.enabled:false}") boolean privateEnabled,
        @Value("${app.review-score-sharing.enabled:false}") boolean sharingEnabled,
        @Value("${app.review-disclosure.enabled:false}") boolean disclosureEnabled,
        @Value("${app.review-appeals.enabled:false}") boolean appealEnabled,
        @Value("${app.review-appeal-access.enabled:false}") boolean accessEnabled) {
        this.tasks=tasks;this.windows=windows;this.scores=scores;this.accounts=accounts;
        this.users=users;this.competitions=competitions;this.clock=clock;
        enabled=privateEnabled && sharingEnabled && disclosureEnabled && appealEnabled && accessEnabled;
    }
    @Transactional(readOnly=true,isolation=Isolation.READ_COMMITTED)
    public Settings settings(long actor,long team,long author) {
        available();var row=own(actor,team,author);var setting=tasks.setting(row.id());
        return new Settings(ReviewAppealAccessDtos.POLICY,setting!=null && setting.allowReview(),setting==null?0:setting.version());
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Settings save(long actor,long team,long author,String key,Save input) {
        available();validate(input);key(key);
        var row=lock(actor,own(actor,team,author),false);
        var hash=hash(row.id()+":"+json.writeValueAsString(input));
        var replay=tasks.ownReplay(actor,team,key);
        if(replay!=null) {
            if(!hash.equals(replay.requestHash))throw conflict("IDEMPOTENCY_CONFLICT");
            return json.readValue(replay.responseJson,Settings.class);
        }
        if(input.allowReview() && tasks.closed(row.id())>0)throw conflict("APPEAL_CLOSED");
        var current=tasks.setting(row.id());long version=current==null?0:current.version();
        if(input.expectedVersion()!=version)throw conflict("APPEAL_AUTHORIZATION_CHANGED");
        var result=new Settings(ReviewAppealAccessDtos.POLICY,input.allowReview(),version+1);
        tasks.save(row.id(),input.allowReview(),version+1,now());
        tasks.audit(row.id(),actor,input.allowReview()?"GRANT":"REVOKE",now());
        tasks.ownRemember(actor,team,key,hash,json.writeValueAsString(result));
        return result;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor,String scope,int page,int size) {
        available();role(actor);
        if(!Set.of("UNCLAIMED","MINE").contains(scope) || page<1 || page>1000000 || size<1 || size>50)throw invalid();
        boolean mine="MINE".equals(scope);
        return new Page(tasks.list(actor,mine,size,(long)(page-1)*size),tasks.count(actor,mine),page,size);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt claim(long actor,String id,String key,Claim input) {
        available();validate(input);key(key);uuid(id);
        var row=lock(actor,tasks.find(id),true);allowed(row);
        var prior=tasks.replay(actor,key);var assignment=tasks.assignment(id);
        String hash=hash(id+":"+json.writeValueAsString(input));
        if(prior!=null) {
            if(!id.equals(prior.appealId()) || !hash.equals(prior.requestHash()))throw conflict("IDEMPOTENCY_CONFLICT");
            if(assignment==null || assignment.reviewerId()!=actor)throw missing();
            return new Receipt(id,"CLAIMED",prior.claimedAt());
        }
        if(assignment!=null)throw conflict("APPEAL_ALREADY_CLAIMED");
        var at=now();tasks.claim(id,actor,at);tasks.audit(id,actor,"CLAIM",at);
        tasks.remember(actor,key,id,hash,at);
        return new Receipt(id,"CLAIMED",at);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Detail detail(long actor,String id) {
        var row=assigned(actor,id);
        var stored=scores.scores(row.teamId(),row.authorId(),row.ownerId());
        var map=new HashMap<String,Integer>();stored.forEach(s->map.put(s.dimension(),s.score()));
        if(map.size()!=5 || !map.keySet().equals(Set.of("COMPLETION","COMMUNICATION","PUNCTUALITY","COLLABORATION","RESPONSIBILITY")))
            throw new IllegalStateException("Incomplete appeal score source");
        var window=windows.read(row.teamId(),Math.min(row.authorId(),row.ownerId()),Math.max(row.authorId(),row.ownerId()));
        if(window==null || !"P10_V1".equals(window.policyVersion()) || window.overlapMicros()<604800000000L)
            throw new IllegalStateException("Invalid appeal membership facts");
        String reason=tasks.reason(id);
        if(reason==null)throw new IllegalStateException("Missing appeal text");
        var result=new Detail(task(row),reason,new Scores(map.get("COMPLETION"),map.get("COMMUNICATION"),map.get("PUNCTUALITY"),map.get("COLLABORATION"),map.get("RESPONSIBILITY")),
            new Facts("P10_V1",true,true),"仅供本次获授权申诉审核；站内成员历史和五维不证明官方报名、参赛或获奖。");
        tasks.audit(id,actor,"DETAIL",now());return result;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void head(long actor,String id) {
        assigned(actor,id);tasks.audit(id,actor,"HEAD",now());
    }
    private CaseRow assigned(long actor,String id) {
        available();uuid(id);var row=lock(actor,tasks.find(id),true);allowed(row);
        var assignment=tasks.assignment(id);
        if(assignment==null || assignment.reviewerId()!=actor)throw missing();return row;
    }
    private Task task(CaseRow row) {return new Task(row.id(),row.submittedAt(),"CLAIMED");}
    // 补充说明和复核沿用原申诉的锁顺序，不能在撤销授权后继续读到内容。
    CaseRow lockFollowup(long actor,String id,boolean reviewer) {
        available();uuid(id);
        var row=tasks.find(id);
        if(row==null || (!reviewer && row.ownerId()!=actor))throw missing();
        return lock(actor,row,reviewer,true);
    }
    CaseRow lockOriginalReader(long actor,String id){return assigned(actor,id);}
    void requireReviewer(long actor){available();role(actor);}
    private void allowed(CaseRow row) {
        if(tasks.closed(row.id())>0)throw missing();
        var grant=tasks.setting(row.id());if(grant==null || !grant.allowReview())throw missing();
    }
    private CaseRow own(long actor,long team,long author) {
        accounts.me(actor);if(actor==author)throw invalid();
        var row=tasks.own(team,author,actor);if(row==null)throw missing();return row;
    }
    /** Decision receipts contain no private text; callers check grant only for a new decision. */
    @Transactional(propagation=Propagation.MANDATORY)
    public CaseRow lockDecisionAssignment(long actor,String id) {
        available();uuid(id);var row=lock(actor,tasks.find(id),true,true);
        var assignment=tasks.assignment(id);
        if(assignment==null || assignment.reviewerId()!=actor)throw missing();return row;
    }
    /** Scope, ordered active actor/owner accounts, then team: shared by grant/revoke/claim/read. */
    private CaseRow lock(long actor,CaseRow row,boolean reviewer) {
        return lock(actor,row,reviewer,false);
    }
    private CaseRow lock(long actor,CaseRow row,boolean reviewer,boolean includeAuthor) {
        if(reviewer)role(actor);
        if(row==null || (reviewer && (actor==row.ownerId() || actor==row.authorId())))throw missing();
        var scope=windows.scope(row.teamId());if(scope==null)throw missing();competitions.lock(scope);
        // Decision delivery references both recipients. Lock every referenced account before team/FK writes.
        var ids=includeAuthor?java.util.stream.LongStream.of(actor,row.ownerId(),row.authorId()):java.util.stream.LongStream.of(actor,row.ownerId());
        for(long id:ids.distinct().sorted().toArray()) {
            var user=users.lockUser(id);
            // The author's extra lock orders FK access; it does not introduce an active-author requirement.
            if(user==null || ((id==actor || id==row.ownerId()) && !"ACTIVE".equals(user.status()))) {
                if(id==actor)throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
                throw missing();
            }
        }
        if(windows.lockTeam(row.teamId())==null)throw missing();
        if(reviewer)role(actor);else accounts.me(actor);
        var latest=tasks.find(row.id());if(latest==null)throw missing();return latest;
    }
    private void role(long actor) {
        accounts.me(actor);if(tasks.role(actor)==0)throw new ApiException(HttpStatus.FORBIDDEN,"REVIEW_APPEAL_ROLE_REQUIRED","当前账号没有申诉审核权限");
    }
    public static void validate(Save input) {
        if(input==null || !ReviewAppealAccessDtos.POLICY.equals(input.policyVersion()) || input.expectedVersion()==null || input.expectedVersion()<0 || input.expectedVersion()>=9007199254740991L || input.allowReview()==null || !Boolean.TRUE.equals(input.confirmed()))throw invalid();
    }
    public static void validate(Claim input) {
        if(input==null || !ReviewAppealAccessDtos.POLICY.equals(input.policyVersion()) || !Boolean.TRUE.equals(input.confirmed()))throw invalid();
    }
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private void available(){if(!enabled)throw missing();}
    private static void uuid(String id){if(id==null || !id.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"))throw invalid();}
    private static void key(String key){if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();}
    private static String hash(String s){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请核对政策、明确确认、版本、任务和操作信息");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"REVIEW_APPEAL_UNAVAILABLE","未找到当前可访问的申诉审核资料");}
    private static ApiException conflict(String code){return new ApiException(HttpStatus.CONFLICT,code,"申诉授权、领取状态或操作键已变化，请重新读取");}
}
