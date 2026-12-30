package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.RecruitmentDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class RecruitmentRevisionService {
    private final TeamService teams;
    private final TeamMapper mapper;
    private final RecruitmentMapper drafts;
    private final RecruitmentRevisionMapper revisions;
    private final RecruitmentSubmissionMapper snapshots;
    private final TeamCompetitionAccess competitions;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    public RecruitmentRevisionService(TeamService teams,TeamMapper mapper,RecruitmentMapper drafts,RecruitmentRevisionMapper revisions,RecruitmentSubmissionMapper snapshots,TeamCompetitionAccess competitions,NotificationService notifications,Clock clock) {
        this.teams=teams;this.mapper=mapper;this.drafts=drafts;this.revisions=revisions;this.snapshots=snapshots;this.competitions=competitions;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public RevisionReceipt begin(long actor,long team,String key,Revise body) {
        var known=teams.detail(actor,team);
        competitions.lock(Long.parseLong(known.scopeId()));
        if(mapper.lockUser(actor)==null || mapper.lock(actor,team)==null) throw missing();
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}")) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供合法操作标识");
        String hash=hash(body);
        var old=mapper.replay(actor,"TEAM_RECRUITMENT_REVISE",team,key);
        if(old!=null) {
            if(!hash.equals(old.requestHash)) throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同一操作标识不能用于不同请求");
            return json.readValue(old.responseJson,RevisionReceipt.class);
        }
        var current=teams.detail(actor,team);
        if(!"ACTIVE".equals(current.lifecycle()) || !"APPROVED".equals(current.reviewStatus()) || current.version()!=body.expectedVersion()) throw changed();
        competitions.requireCreation(Long.parseLong(current.scopeId()),Long.parseLong(current.competitionRevisionId()),clock.instant());
        Long base=revisions.approved(team);
        var snapshot=base==null?null:snapshots.read(team,base);
        if(snapshot==null || !"APPROVED".equals(snapshot.state) || snapshots.pending(team)!=null) throw changed();
        if(revisions.begin(team,current.version())!=1) throw changed();
        drafts.event(team,current.version()+1,actor);
        notifications.publishRecruitmentRevision(actor,Long.parseLong(current.scopeId()),Long.parseLong(current.competitionRevisionId()),team,current.version()+1);
        var receipt=new RevisionReceipt(Long.toString(team),current.version()+1,Long.toString(base));
        mapper.remember(actor,"TEAM_RECRUITMENT_REVISE",team,key,hash,json.writeValueAsString(receipt));
        return receipt;
    }
    private String hash(Revise body) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"RECRUITMENT_REVISION_CONFLICT","团队或招募版本已变化，请重新读取");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问团队");}
}
