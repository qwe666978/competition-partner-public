package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.TeamDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class RecruitmentClosureService {
    private final AccountService accounts;
    private final TeamCompetitionAccess competitions;
    private final TeamMapper teams;
    private final RecruitmentClosureMapper recruitment;
    private final NotificationService notifications;
    private final ObjectMapper json = new ObjectMapper();

    public RecruitmentClosureService(AccountService accounts,TeamCompetitionAccess competitions,TeamMapper teams,
        RecruitmentClosureMapper recruitment,NotificationService notifications) {
        this.accounts=accounts;this.competitions=competitions;this.teams=teams;this.recruitment=recruitment;this.notifications=notifications;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public RecruitmentCloseReceipt close(long actor,long id,String key,RecruitmentClose input) {
        accounts.me(actor);
        var known=teams.own(actor,id);
        if(known==null) throw missing();
        competitions.lock(known.scopeId);
        if(teams.lockUser(actor)==null) throw missing();
        var team=teams.lock(actor,id);
        if(team==null) throw missing();
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}")) throw invalid();
        var body=new RecruitmentClose(input.expectedVersion(),input.reason().strip());
        String digest=hash(body);
        var old=teams.replay(actor,"TEAM_RECRUITMENT_CLOSE",id,key);
        if(old!=null) {
            if(!digest.equals(old.requestHash)) throw conflict("IDEMPOTENCY_CONFLICT","同一操作标识不能用于不同请求");
            return json.readValue(old.responseJson,RecruitmentCloseReceipt.class);
        }
        if(body.reason().isBlank()) throw invalid();
        if(!"ACTIVE".equals(team.lifecycle) || !"OPEN".equals(team.recruitmentStatus) || team.version!=body.expectedVersion())
            throw conflict("RECRUITMENT_CLOSE_CONFLICT","团队、招募开关或版本已变化，请重新读取");
        if(recruitment.close(id,actor,team.version)!=1)
            throw conflict("RECRUITMENT_CLOSE_CONFLICT","招募开关已变化");
        teams.event(id,actor,"RECRUIT_CLOSED",team.version+1,body.reason());
        for(long recipient:recruitment.recipients(id))
            notifications.publishRecruitmentClosure(recipient,team.scopeId,team.creationRevisionId,id,team.version+1);
        var result=new RecruitmentCloseReceipt(Long.toString(id),team.version+1,"CLOSED");
        teams.remember(actor,"TEAM_RECRUITMENT_CLOSE",id,key,digest,json.writeValueAsString(result));
        return result;
    }

    private String hash(Object body) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e) {throw new IllegalStateException(e);}
    }
    private static ApiException missing() {return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可管理的团队");}
    private static ApiException invalid() {return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请填写关闭原因及合法操作标识");}
    private static ApiException conflict(String code,String message) {return new ApiException(HttpStatus.CONFLICT,code,message);}
}
