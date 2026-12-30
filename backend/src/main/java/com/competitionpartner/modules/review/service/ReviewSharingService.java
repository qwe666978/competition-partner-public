package com.competitionpartner.modules.review.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.review.dto.*;
import com.competitionpartner.modules.review.dto.ReviewSharingDtos.*;
import com.competitionpartner.modules.review.mapper.*;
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
public class ReviewSharingService {
    private final AccountService accounts;
    private final CooperationWindowMapper windows;
    private final ReviewStorageMapper reviews;
    private final ReviewSharingMapper sharing;
    private final TeamCompetitionAccess competitions;
    private final UserBlockMapper users;
    private final Clock clock;
    private final boolean enabled;
    private final ReviewDisclosureService disclosures;
    private final ObjectMapper json=new ObjectMapper();
    public ReviewSharingService(AccountService accounts,CooperationWindowMapper windows,ReviewStorageMapper reviews,
        ReviewSharingMapper sharing,TeamCompetitionAccess competitions,UserBlockMapper users,Clock clock,ReviewDisclosureService disclosures,
        @Value("${app.private-reviews.enabled:false}") boolean privateEnabled,
        @Value("${app.review-score-sharing.enabled:false}") boolean sharingEnabled){
        this.accounts=accounts;this.windows=windows;this.reviews=reviews;this.sharing=sharing;
        this.competitions=competitions;this.users=users;this.clock=clock;this.disclosures=disclosures;this.enabled=privateEnabled && sharingEnabled;
    }
    @Transactional(readOnly=true,isolation=Isolation.READ_COMMITTED)
    public Settings settings(long actor,long team,long target){
        available();authorize(actor,team,target);own(actor,team,target);
        var row=sharing.read(team,actor,target);
        return new Settings(ReviewSharingDtos.POLICY,row!=null && row.allowScores(),row==null?0:row.version());
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Settings save(long actor,long team,long target,String key,Save input){
        available();accounts.me(actor);validate(input);
        if(actor==target || key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
        var scope=windows.scope(team);if(scope==null)throw missing();
        competitions.lock(scope);
        var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(windows.lockTeam(team)==null)throw missing();
        authorize(actor,team,target);own(actor,team,target);
        var hash=hash(target,input);var replay=sharing.replay(team,actor,key);
        if(replay!=null){
            if(!hash.equals(replay.requestHash()))throw conflict("操作键已用于其他展示授权请求");
            return new Settings(ReviewSharingDtos.POLICY,replay.allowScores(),replay.resultVersion());
        }
        var current=sharing.read(team,actor,target);long version=current==null?0:current.version();
        if(input.expectedVersion()!=version || version>=9007199254740991L)throw conflict("展示授权已变化，请重新读取");
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        sharing.save(team,actor,target,input.allowScores(),version+1,now);
        sharing.remember(team,actor,target,key,hash,input.allowScores(),version+1,now);
        return new Settings(ReviewSharingDtos.POLICY,input.allowScores(),version+1);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Received received(long actor,long team,long author){
        return received(actor,team,author,true);
    }
    @Transactional(readOnly=true,isolation=Isolation.READ_COMMITTED)
    public Received receivedHead(long actor,long team,long author){
        return received(actor,team,author,false);
    }
    private Received received(long actor,long team,long author,boolean bodyRequest){
        available();
        if(bodyRequest && disclosures.enabled()){
            accounts.me(actor);
            var scope=windows.scope(team);if(scope==null)throw missing();
            competitions.lock(scope);
            var user=users.lockUser(actor);
            if(user==null || !"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
            if(windows.lockTeam(team)==null)throw missing();
        }
        authorize(actor,team,author);
        // Floor rather than round nanoseconds: the database boundary has microsecond precision.
        var rows=sharing.received(team,actor,author,clock.instant().truncatedTo(ChronoUnit.MICROS));
        if(rows.isEmpty())throw missing();
        var map=new HashMap<String,Integer>();rows.forEach(s->map.put(s.dimension(),s.score()));
        if(map.size()!=5 || !map.keySet().equals(Set.of("COMPLETION","COMMUNICATION","PUNCTUALITY","COLLABORATION","RESPONSIBILITY")))
            throw new IllegalStateException("Incomplete shared review scores");
        var result=new Received(new PrivateReviewDtos.Scores(map.get("COMPLETION"),map.get("COMMUNICATION"),map.get("PUNCTUALITY"),map.get("COLLABORATION"),map.get("RESPONSIBILITY")),ReviewSharingDtos.NOTICE);
        if(bodyRequest && disclosures.enabled())disclosures.record(actor,team,author);
        return result;
    }
    private void available(){if(!enabled)throw missing();}
    private void authorize(long actor,long team,long target){
        accounts.me(actor);if(actor==target)throw invalid();
        if(windows.history(team,actor).isEmpty() || windows.history(team,target).isEmpty())throw missing();
    }
    private void own(long actor,long team,long target){if(reviews.exists(team,actor,target)==0)throw missing();}
    static void validate(Save input){
        if(input==null || !ReviewSharingDtos.POLICY.equals(input.policyVersion()) || input.expectedVersion()==null || input.expectedVersion()<0 || input.expectedVersion()>=9007199254740991L || input.allowScores()==null || !Boolean.TRUE.equals(input.confirmed()))throw invalid();
    }
    private String hash(long target,Save input){
        try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest((target+":"+json.writeValueAsString(input)).getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请核对展示政策、版本、授权及明确确认");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问的评价展示资料");}
    private static ApiException conflict(String message){return new ApiException(HttpStatus.CONFLICT,"SHARING_CONFLICT",message);}
}
