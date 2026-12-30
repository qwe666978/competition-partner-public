package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.TeamSourceMigrationDtos.*;
import com.competitionpartner.modules.team.mapper.*;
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
public class TeamSourceMigrationService {
    private static final String OPERATION="TEAM_SOURCE_MIGRATE";
    private final TeamService teams;
    private final TeamMapper mapper;
    private final TeamSourceMigrationMapper migrations;
    private final RecruitmentSubmissionMapper submissions;
    private final TeamCompetitionAccess competitions;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    public TeamSourceMigrationService(TeamService teams,TeamMapper mapper,TeamSourceMigrationMapper migrations,
            RecruitmentSubmissionMapper submissions,TeamCompetitionAccess competitions,NotificationService notifications,Clock clock) {
        this.teams=teams;this.mapper=mapper;this.migrations=migrations;this.submissions=submissions;
        this.competitions=competitions;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt migrate(long actor,long id,String key,Migrate body) {
        var known=teams.detail(actor,id);
        long scope=Long.parseLong(known.scopeId());
        competitions.lock(scope);
        if(mapper.lockUser(actor)==null || mapper.lock(actor,id)==null)
            throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问团队");
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))invalid("请提供合法操作标识");
        var request=new Migrate(body.expectedVersion(),body.expectedBoundRevisionId(),body.targetCompetitionRevisionId(),
            body.reason().strip(),body.confirmed(),body.eligibilityAcknowledged());
        if(request.reason().isBlank() || !Boolean.TRUE.equals(request.confirmed()) || !Boolean.TRUE.equals(request.eligibilityAcknowledged()))
            invalid("请填写原因并明确确认来源及资格原文");
        String hash=hash(request);
        var previous=mapper.replay(actor,OPERATION,id,key);
        if(previous!=null) {
            if(!hash.equals(previous.requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同键不能用于不同迁移");
            return json.readValue(previous.responseJson,Receipt.class);
        }
        var current=teams.detail(actor,id);
        var source=competitions.migrationSource(scope);
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var preview=TeamSourceMigrationPreviewService.evaluate(current,source,submissions.pending(id)!=null,now);
        if(current.version()!=request.expectedVersion() || !current.competitionRevisionId().equals(request.expectedBoundRevisionId().toString()))
            conflict("团队或绑定来源已变化，请重新读取");
        if(!preview.automaticChecksPassed())conflict("迁移条件不通过："+String.join(",",preview.blockers()));
        if(!source.revisionId().equals(request.targetCompetitionRevisionId().toString()))conflict("目标不是本届次赛道当前公开已审版本");
        if(migrations.migrate(id,current.version(),request.expectedBoundRevisionId(),request.targetCompetitionRevisionId())!=1)
            conflict("团队版本已变化");
        var event=new TeamSourceMigrationMapper.Event();
        event.team=id;event.scope=scope;event.actor=actor;event.source=request.expectedBoundRevisionId();
        event.target=request.targetCompetitionRevisionId();event.version=current.version()+1;event.reason=request.reason();event.now=now;
        migrations.event(event);
        for(long recipient:migrations.recipients(id))
            notifications.publishTeamSourceMigration(recipient,scope,event.target,id,event.version);
        var receipt=new Receipt(event.id.toString(),Long.toString(id),event.version,Long.toString(event.source),Long.toString(event.target),true);
        mapper.remember(actor,OPERATION,id,key,hash,json.writeValueAsString(receipt));
        return receipt;
    }
    private String hash(Migrate body) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static void invalid(String message){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST",message);}
    private static void conflict(String message){throw new ApiException(HttpStatus.CONFLICT,"TEAM_SOURCE_MIGRATION_CONFLICT",message);}
}
