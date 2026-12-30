package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.TeamMembershipDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.user.service.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class TeamMemberRemovalService {
    private final AccountService accounts;
    private final UserBlockService blocks;
    private final TeamCompetitionAccess competitions;
    private final TeamMembershipMapper members;
    private final TeamApplicationMapper applications;
    private final TeamMapper teams;
    private final TeamJoinMapper joins;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    public TeamMemberRemovalService(AccountService accounts, UserBlockService blocks, TeamCompetitionAccess competitions,
        TeamMembershipMapper members, TeamApplicationMapper applications, TeamMapper teams, TeamJoinMapper joins,
        NotificationService notifications, Clock clock) {
        this.accounts=accounts; this.blocks=blocks; this.competitions=competitions; this.members=members;
        this.applications=applications; this.teams=teams; this.joins=joins; this.notifications=notifications; this.clock=clock;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt remove(long actor, long teamId, long id, String key, Remove input) {
        accounts.me(actor);
        var known=members.captainTarget(actor,teamId,id);
        if(known==null) throw missing();
        if(known.userId==actor) throw conflict("CANNOT_REMOVE_CAPTAIN","队长不能移除自己");
        competitions.lock(known.scopeId);
        // Lock both accounts in the same order as join; ending an existing relation is not a new interaction.
        blocks.lockPair(actor,known.userId);
        var team=applications.lockContext(teamId);
        if(team==null || team.captainId()!=actor) throw missing();
        var member=members.lockTarget(teamId,id);
        if(member==null) throw missing();
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供合法操作标识");
        var body=new Remove(input.expectedTeamVersion(),input.reason().strip());
        String digest=hash(body);
        var old=teams.replay(actor,"TEAM_MEMBER_REMOVE",id,key);
        if(old!=null) {
            if(!digest.equals(old.requestHash)) throw conflict("IDEMPOTENCY_CONFLICT","同键不能用于不同请求");
            return json.readValue(old.responseJson,Receipt.class);
        }
        if(body.reason().isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请填写移除原因");
        if(member.userId==team.captainId())
            throw conflict("CANNOT_REMOVE_CAPTAIN","不能移除队长成员关系");
        if(!"ACTIVE".equals(team.lifecycle()) || team.version()!=body.expectedTeamVersion() || member.leftAt!=null)
            throw conflict("MEMBERSHIP_CHANGED","成员关系或团队版本已变化，请重新读取");
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(members.release(member.userId,teamId,id)!=1 || members.remove(actor,teamId,id,now,body.reason())!=1
            || joins.advance(teamId,team.version())!=1)
            throw conflict("MEMBERSHIP_CHANGED","成员关系已变化");
        teams.event(teamId,actor,"REMOVED",team.version()+1,body.reason());
        notifications.publishMemberRemoval(member.userId,known.scopeId,known.creationRevisionId,teamId,id,false);
        notifications.publishMemberRemoval(actor,known.scopeId,known.creationRevisionId,teamId,id,true);
        var receipt=new Receipt(Long.toString(id),Long.toString(teamId),team.version()+1,"REMOVED");
        teams.remember(actor,"TEAM_MEMBER_REMOVE",id,key,digest,json.writeValueAsString(receipt));
        return receipt;
    }

    private String hash(Object input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可管理的本队成员关系");
    }
    private static ApiException conflict(String code,String message) {
        return new ApiException(HttpStatus.CONFLICT,code,message);
    }
}
