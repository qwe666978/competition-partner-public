package com.competitionpartner.modules.review.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.review.domain.StoredReview;
import com.competitionpartner.modules.review.dto.PrivateReviewDtos.*;
import com.competitionpartner.modules.review.mapper.*;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class PrivateReviewService {
    private final AccountService accounts;
    private final CooperationWindowMapper windows;
    private final ReviewStorageMapper reviews;
    private final PrivateReviewMapper privateReviews;
    private final TeamCompetitionAccess competitions;
    private final UserBlockMapper users;
    private final Clock clock;
    private final boolean enabled;
    private final ObjectMapper json=new ObjectMapper();
    public PrivateReviewService(AccountService accounts,CooperationWindowMapper windows,ReviewStorageMapper reviews,
            PrivateReviewMapper privateReviews,TeamCompetitionAccess competitions,UserBlockMapper users,Clock clock,
            @Value("${app.private-reviews.enabled:false}") boolean enabled){
        this.accounts=accounts;this.windows=windows;this.reviews=reviews;this.privateReviews=privateReviews;
        this.competitions=competitions;this.users=users;this.clock=clock;this.enabled=enabled;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public View read(long actor,long team,long target){
        available();authorize(actor,team,target);
        var row=reviews.read(team,actor,target);if(row==null)throw missing();
        var scores=new HashMap<String,Integer>();reviews.scores(team,actor,target).forEach(s->scores.put(s.dimension(),s.score()));
        if(scores.size()!=5 || !scores.keySet().equals(Set.of("COMPLETION","COMMUNICATION","PUNCTUALITY","COLLABORATION","RESPONSIBILITY")))
            throw new IllegalStateException("Incomplete private review");
        return new View(row.policyVersion(),row.submittedAt(),new Scores(scores.get("COMPLETION"),scores.get("COMMUNICATION"),
            scores.get("PUNCTUALITY"),scores.get("COLLABORATION"),scores.get("RESPONSIBILITY")),privateReviews.explanation(team,actor,target));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt submit(long actor,long team,long target,String key,Submit input){
        available();accounts.me(actor);validate(input);
        if(actor==target || key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
        var scope=windows.scope(team);if(scope==null)throw missing();
        competitions.lock(scope);
        var account=users.lockUser(actor);
        if(account==null || !"ACTIVE".equals(account.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(windows.lockTeam(team)==null)throw missing();
        authorize(actor,team,target);
        var hash=hash(target,input);var replay=privateReviews.replay(actor,team,key);
        if(replay!=null){
            if(!replay.requestHash.equals(hash))throw conflict("IDEMPOTENCY_CONFLICT","操作键已用于其他评分请求");
            return json.readValue(replay.responseJson,Receipt.class);
        }
        var window=windows.read(team,Math.min(actor,target),Math.max(actor,target));
        if(window==null)throw conflict("PREPARATION_REQUIRED","请先明确准备合作窗口");
        if(reviews.exists(team,actor,target)>0)throw conflict("ALREADY_REVIEWED","本人在该团队已评价该对象");
        var now=clock.instant();
        if(now.isBefore(window.opensAt()))throw conflict("COOLING_OFF","仍在冷静期");
        if(!now.isBefore(window.closesAt()))throw conflict("WINDOW_EXPIRED","评分日期窗口已结束");
        var submittedAt=now.truncatedTo(ChronoUnit.MICROS);
        privateReviews.insert(new StoredReview(team,actor,target,Math.min(actor,target),Math.max(actor,target),"P10_V1",submittedAt),input.explanation());
        var scores=input.scores();
        reviews.insertScore(team,actor,target,"COMPLETION",scores.completion());
        reviews.insertScore(team,actor,target,"COMMUNICATION",scores.communication());
        reviews.insertScore(team,actor,target,"PUNCTUALITY",scores.punctuality());
        reviews.insertScore(team,actor,target,"COLLABORATION",scores.collaboration());
        reviews.insertScore(team,actor,target,"RESPONSIBILITY",scores.responsibility());
        var receipt=new Receipt(true,"P10_V1",submittedAt);
        privateReviews.remember(actor,team,key,hash,json.writeValueAsString(receipt));
        return receipt;
    }
    private void available(){if(!enabled)throw missing();}
    private void authorize(long actor,long team,long target){
        accounts.me(actor);if(actor==target)throw invalid();
        if(windows.history(team,actor).isEmpty() || windows.history(team,target).isEmpty())throw missing();
    }
    private static void validate(Submit input){
        if(input==null || !"P10_V1".equals(input.policyVersion()) || !Boolean.TRUE.equals(input.confirmed()) || input.scores()==null)throw invalid();
        var s=input.scores();for(Integer n:Arrays.asList(s.completion(),s.communication(),s.punctuality(),s.collaboration(),s.responsibility()))if(n==null || n<1 || n>5)throw invalid();
        String text=input.explanation();if(text!=null){
            if(text.codePointCount(0,text.length())>1000)throw invalid();
            for(int i=0;i<text.length();i++){char ch=text.charAt(i);if(Character.isHighSurrogate(ch)){if(++i>=text.length() || !Character.isLowSurrogate(text.charAt(i)))throw invalid();}else if(Character.isLowSurrogate(ch))throw invalid();}
        }
    }
    private String hash(long target,Submit input){
        try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest((target+":"+json.writeValueAsString(input)).getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请明确确认、完整填写五维整数评分及限长说明");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问的私有评价");}
    private static ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}
}
