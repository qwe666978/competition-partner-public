package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.EvidenceReviewDtos.*;
import com.competitionpartner.modules.resume.mapper.*;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class EvidenceReviewService {
    public static final String POLICY="EVIDENCE_REVIEW_V1";
    private final ExperienceService experiences;private final ExperienceMapper versions;private final EvidenceMapper evidence;private final ExperienceAwardMapper awards;private final EvidenceReviewMapper reviews;private final EvidenceDecisionMapper decisions;private final UserBlockMapper users;private final AccountService accounts;private final PrivateEvidenceStore store;private final Clock clock;
    public EvidenceReviewService(ExperienceService experiences,ExperienceMapper versions,EvidenceMapper evidence,ExperienceAwardMapper awards,EvidenceReviewMapper reviews,EvidenceDecisionMapper decisions,UserBlockMapper users,AccountService accounts,PrivateEvidenceStore store,Clock clock){this.experiences=experiences;this.versions=versions;this.evidence=evidence;this.awards=awards;this.reviews=reviews;this.decisions=decisions;this.users=users;this.accounts=accounts;this.store=store;this.clock=clock;}
    private void own(long actor,String id,long version){
        experiences.read(actor,id);if(version<1||version>9007199254740991L)throw invalid();
        if(versions.readVersion(actor,id,version)==null)throw missing();
    }
    private void lockOwner(long actor){var user=users.lockUser(actor);accounts.me(actor);if(user==null||!"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor,String id,long version,int page,int size){
        own(actor,id,version);if(page<1||page>1000000||size<1||size>50)throw invalid();
        return new Page(reviews.list(id,version,size,(long)(page-1)*size),reviews.count(id,version),page,size);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Detail read(long actor,String id,long version,String request){own(actor,id,version);var row=require(id,version,request);return new Detail(row,reviews.files(request),decisions.read(request));}
    private Row require(String id,long version,String request){ExperienceAwardService.validateAwardId(request);var row=reviews.read(id,version,request);if(row==null)throw missing();return row;}
    public static List<String> validate(Submit input,String key){
        key(key);if(input==null||!POLICY.equals(input.policyVersion())||!Boolean.TRUE.equals(input.consentAccepted())||input.fileIds()==null||input.fileIds().isEmpty()||input.fileIds().size()>5)throw invalid();
        if(input.awardId()!=null)ExperienceAwardService.validateAwardId(input.awardId());
        for(String file:input.fileIds())ExperienceAwardService.validateAwardId(file);
        if(new HashSet<>(input.fileIds()).size()!=input.fileIds().size())throw invalid();
        return input.fileIds().stream().sorted().toList();
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt submit(long actor,String id,long version,String key,Submit input){
        own(actor,id,version);var selected=validate(input,key);lockOwner(actor);own(actor,id,version);
        String hash=digest("SUBMIT:"+POLICY+":"+version+":"+input.awardId()+":"+String.join(",",selected));
        var replay=replay(id,key,hash);if(replay!=null)return replay;
        if(input.awardId()!=null&&awards.read(id,version).stream().noneMatch(a->a.awardId().equals(input.awardId())))throw missing();
        if(reviews.pending(id,version,input.awardId()==null?"EXPERIENCE":input.awardId())>0)throw new ApiException(HttpStatus.CONFLICT,"EVIDENCE_REVIEW_PENDING","该版本和目标已有待审申请");
        if(reviews.approved(id,version,input.awardId()==null?"EXPERIENCE":input.awardId())>0)throw new ApiException(HttpStatus.CONFLICT,"EVIDENCE_REVIEW_APPROVED","该版本和目标已有通过结论，不能重复申请");
        store.requireEnabled();
        for(String file:selected){
            var f=evidence.find(id,version,file);
            if(f==null||!Objects.equals(f.awardId(),input.awardId()))throw missing();
            try{store.read(f.id(),f.byteSize(),f.sha256());}catch(IOException e){throw new ApiException(HttpStatus.CONFLICT,"EVIDENCE_UNAVAILABLE","所选材料暂不可用，请核对后再提交");}
        }
        String request=UUID.randomUUID().toString();var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        reviews.insert(request,id,version,actor,input.awardId(),now);
        for(String file:selected)reviews.selectFile(request,file);
        var receipt=new Receipt(request,1,"PENDING",now);reviews.remember(id,key,hash,actor,"SUBMIT",receipt);return receipt;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt withdraw(long actor,String id,long version,String request,String key,Withdraw input){
        own(actor,id,version);key(key);ExperienceAwardService.validateAwardId(request);
        if(input==null||input.expectedRequestVersion()==null||input.expectedRequestVersion()<1||input.expectedRequestVersion()>9007199254740991L)throw invalid();
        lockOwner(actor);own(actor,id,version);
        String hash=digest("WITHDRAW:"+version+":"+request+":"+input.expectedRequestVersion());var replay=replay(id,key,hash);if(replay!=null)return replay;
        var row=require(id,version,request);
        if(!"PENDING".equals(row.status())||row.requestVersion()!=input.expectedRequestVersion()||row.requestVersion()>=9007199254740991L)throw changed();
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(reviews.withdraw(request,row.requestVersion(),now)!=1)throw changed();
        var receipt=new Receipt(request,row.requestVersion()+1,"WITHDRAWN",now);reviews.remember(id,key,hash,actor,"WITHDRAW",receipt);return receipt;
    }
    private Receipt replay(String id,String key,String hash){var previous=reviews.receipt(id,key);if(previous==null)return null;if(!previous.requestHash().equals(hash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同审核申请请求");return previous.receipt();}
    private static void key(String key){if(key==null||!key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();}
    private static String digest(String text){return PrivateEvidenceStore.digest(text.getBytes(StandardCharsets.UTF_8));}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"EVIDENCE_REVIEW_INVALID","请核对材料清单、独立授权、申请版本及操作键");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"EVIDENCE_REVIEW_NOT_FOUND","未找到可访问的申请、版本、奖项或材料");}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"EVIDENCE_REVIEW_CHANGED","申请已变化或不再待审，请重新读取");}
}
