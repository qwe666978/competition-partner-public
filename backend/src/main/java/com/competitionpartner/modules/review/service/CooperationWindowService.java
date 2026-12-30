package com.competitionpartner.modules.review.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.review.domain.*;
import com.competitionpartner.modules.review.dto.CooperationWindowDtos.*;
import com.competitionpartner.modules.review.mapper.CooperationWindowMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class CooperationWindowService {
    private final CooperationWindowMapper windows;
    private final TeamCompetitionAccess competitions;
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    private final ReviewEligibilityCalculator calculator=new ReviewEligibilityCalculator();
    public CooperationWindowService(CooperationWindowMapper windows,TeamCompetitionAccess competitions,
            AccountService accounts,UserBlockMapper users,Clock clock){
        this.windows=windows;this.competitions=competitions;this.accounts=accounts;this.users=users;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public View read(long actor,long team,long target){
        authorize(actor,team,target);
        var w=windows.read(team,Math.min(actor,target),Math.max(actor,target));
        if(w==null)return new View("NOT_PREPARED","P10_V1",null,null,null);
        var now=clock.instant();
        String state=now.isBefore(w.opensAt())?"COOLING_OFF":!now.isBefore(w.closesAt())?"WINDOW_EXPIRED":"WINDOW_OPEN";
        return new View(state,w.policyVersion(),w.terminationAt(),w.opensAt(),w.closesAt());
    }
    /** A read-only preparation hint, never a scoring permission or a saved source choice. */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PreparationCheck checkPreparation(long actor,long team,long target){
        var histories=authorize(actor,team,target);
        if(windows.read(team,Math.min(actor,target),Math.max(actor,target))!=null)
            return new PreparationCheck("ALREADY_PREPARED","P10_V1");
        var t=windows.readTeam(team);
        if(t==null)throw missing();
        var source=competitions.reviewSource(t.scopeId(),t.revisionId());
        if(source==null)return new PreparationCheck("SOURCE_UNAVAILABLE","P10_V1");
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var result=calculator.evaluate(new ReviewEligibility.Request(team,actor,target,true,false,now,
            periods(histories.actor()),periods(histories.target()),t.endedAt(),source.endsAt()));
        String state=switch(result.state()){
            case INSUFFICIENT_OVERLAP -> "INSUFFICIENT_OVERLAP";
            case COOPERATION_NOT_ENDED -> "COOPERATION_NOT_ENDED";
            case COOLING_OFF,WINDOW_EXPIRED,ELIGIBLE -> "READY_TO_PREPARE";
            default -> throw new IllegalStateException("Unexpected preparation state");
        };
        return new PreparationCheck(state,"P10_V1");
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt prepare(long actor,long team,long target,String key,Prepare input){
        accounts.me(actor);
        if(actor==target || input==null || !"P10_V1".equals(input.policyVersion()) || !Boolean.TRUE.equals(input.confirmed())
                || key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
        Long scope=windows.scope(team);if(scope==null)throw missing();
        competitions.lock(scope); // Same order as member/lifecycle/source writes: scope, actor, team.
        var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        var t=windows.lockTeam(team);if(t==null)throw missing();
        var a=windows.history(team,actor);var b=windows.history(team,target);
        if(a.isEmpty() || b.isEmpty())throw missing();
        String hash=hash(target);
        var old=windows.replay(actor,team,key);
        if(old!=null){
            if(!old.requestHash.equals(hash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于其他请求");
            return json.readValue(old.responseJson,Receipt.class);
        }
        long low=Math.min(actor,target),high=Math.max(actor,target);
        var w=windows.read(team,low,high);
        if(w==null){
            var source=competitions.reviewSource(t.scopeId(),t.revisionId());
            if(source==null)throw new ApiException(HttpStatus.CONFLICT,"REVIEW_SOURCE_UNAVAILABLE","团队绑定来源不满足已审条件");
            var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
            var result=calculator.evaluate(new ReviewEligibility.Request(team,actor,target,true,false,now,
                periods(a),periods(b),t.endedAt(),source.endsAt()));
            // Window preparation does not query submitted reviews or grant scoring permission.
            if(result.terminationAt()==null)throw new ApiException(HttpStatus.CONFLICT,"REVIEW_WINDOW_NOT_READY",
                result.state()==ReviewEligibility.State.INSUFFICIENT_OVERLAP?"共同合作时长尚未达到要求":"合作尚未有效终止");
            var lowHistory=actor==low?a:b;var highHistory=actor==high?a:b;
            long micros=Math.addExact(Math.multiplyExact(result.overlap().getSeconds(),1000000L),result.overlap().getNano()/1000);
            w=new CooperationWindow(team,t.scopeId(),low,high,lowHistory.get(0).id(),highHistory.get(0).id(),
                source.revisionId(),source.endsAt(),t.endedAt(),result.policyVersion(),micros,result.thresholdReachedAt(),
                result.terminationAt(),result.opensAt(),result.closesAt(),actor,now);
            windows.insert(w);
        }
        var receipt=new Receipt(true,w.policyVersion(),w.terminationAt(),w.opensAt(),w.closesAt());
        windows.remember(actor,team,key,hash,json.writeValueAsString(receipt));
        return receipt;
    }
    private record Histories(List<CooperationWindowMapper.Member> actor,List<CooperationWindowMapper.Member> target) {}
    private Histories authorize(long actor,long team,long target){
        accounts.me(actor);
        if(actor==target)throw invalid();
        var a=windows.history(team,actor);var b=windows.history(team,target);
        if(a.isEmpty() || b.isEmpty())throw missing();
        return new Histories(a,b);
    }
    private static List<CooperationTimeline.Membership> periods(List<CooperationWindowMapper.Member> members){
        return members.stream().map(m->new CooperationTimeline.Membership(m.joinedAt(),m.leftAt())).toList();
    }
    private static String hash(long target){
        try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(
            ("P10_V1:"+target+":true").getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问的合作窗口");}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请核对对象、政策、操作键并明确确认准备");}
}
