package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.skill.SkillCatalog;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.dto.TeamMatchingDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class TeamMatchingDraftService {
    private static final String OPERATION="TEAM_MATCHING_DRAFT_SAVE";
    private final TeamService access;
    private final TeamMapper teams;
    private final RecruitmentMapper drafts;
    private final TeamMatchingTagsMapper tags;
    private final TeamCompetitionAccess competitions;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    public TeamMatchingDraftService(TeamService access,TeamMapper teams,RecruitmentMapper drafts,TeamMatchingTagsMapper tags,
            TeamCompetitionAccess competitions,NotificationService notifications,Clock clock) {
        this.access=access;this.teams=teams;this.drafts=drafts;this.tags=tags;this.competitions=competitions;this.notifications=notifications;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Draft read(long actor,long team) {
        var owned=access.detail(actor,team);
        return new Draft(owned.id(),owned.version(),owned.reviewStatus(),owned.lifecycle(),new Tags(tags.draft(team,"GOAL"),tags.draft(team,"COOPERATION")));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public TeamDtos.Receipt save(long actor,long team,String key,Update input) {
        var known=access.detail(actor,team);
        competitions.lock(Long.parseLong(known.scopeId()));
        if(teams.lockUser(actor)==null)throw missing();
        var locked=teams.lock(actor,team);if(locked==null)throw missing();
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid("请提供合法操作标识");
        var body=new Update(input.expectedVersion(),selection(input.goals(),SkillCatalog.GOAL_CODES),selection(input.cooperationPreferences(),SkillCatalog.PREFERENCE_CODES));
        if(body.expectedVersion()==null || body.expectedVersion()<1)throw invalid("请提供有效团队版本");
        String hash=hash(body);var previous=teams.replay(actor,OPERATION,team,key);
        if(previous!=null) {
            if(!hash.equals(previous.requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同键不能用于不同匹配条件");
            return json.readValue(previous.responseJson,TeamDtos.Receipt.class);
        }
        var current=access.detail(actor,team);
        if(!"ACTIVE".equals(locked.lifecycle) || !"DRAFT".equals(current.reviewStatus()) || locked.version==Long.MAX_VALUE || locked.version!=body.expectedVersion()
            || current.memberCount()<1 || current.memberCount()>current.capacity())throw changed();
        var now=clock.instant();var rules=competitions.requireCreation(locked.scopeId,locked.sourceRevisionId(),now);
        if(current.capacity()<rules.minimum() || current.capacity()>rules.maximum() || !current.recruitmentDeadline().isAfter(now) || current.recruitmentDeadline().isAfter(rules.closesAt()))throw changed();
        tags.clear(team);
        for(String goal:body.goals())tags.put(team,"GOAL",goal);
        for(String preference:body.cooperationPreferences())tags.put(team,"COOPERATION",preference);
        if(drafts.version(team,locked.version)!=1)throw changed();
        drafts.event(team,locked.version+1,actor);
        notifications.publishTeamDraft(actor,locked.scopeId,locked.sourceRevisionId(),team,locked.version+1);
        var receipt=new TeamDtos.Receipt(Long.toString(team),locked.version+1,"ACTIVE");
        teams.remember(actor,OPERATION,team,key,hash,json.writeValueAsString(receipt));return receipt;
    }
    private static List<String> selection(List<String> input,Set<String> allowed) {
        if(input==null || input.size()>4 || input.stream().anyMatch(Objects::isNull) || new HashSet<>(input).size()!=input.size() || !allowed.containsAll(input))
            throw invalid("请完整提供不重复的有效合作目标和偏好；空列表表示未填写");
        return input.stream().sorted().toList();
    }
    private String hash(Update body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"TEAM_MATCHING_DRAFT_CHANGED","团队、来源或草稿版本已变化，请重新读取");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问团队");}
    private static ApiException invalid(String message){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST",message);}
}
