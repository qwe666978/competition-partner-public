package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.team.domain.PublicRecruitmentRow;
import com.competitionpartner.modules.team.dto.PublicRecruitmentDtos.*;
import com.competitionpartner.modules.team.mapper.PublicRecruitmentMapper;
import com.competitionpartner.modules.team.mapper.RecruitmentSubmissionMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PublicRecruitmentService {
    private final PublicRecruitmentMapper mapper;
    private final RecruitmentSubmissionMapper snapshots;
    private final TeamCompetitionAccess competitions;
    private final Clock clock;
    private final EsportsJobRules jobs;
    @org.springframework.beans.factory.annotation.Value("${app.esports.enabled:false}") private boolean esportsEnabled;
    public PublicRecruitmentService(PublicRecruitmentMapper mapper,RecruitmentSubmissionMapper snapshots,TeamCompetitionAccess competitions,Clock clock,EsportsJobRules jobs) {
        this.jobs=jobs;
        this.mapper=mapper;this.snapshots=snapshots;this.competitions=competitions;this.clock=clock;
    }

    @Transactional(readOnly=true)
    public List<ActiveCompetition> activeCompetitions() {
        var filter=RecruitmentSearch.validate(null,null,"APPROVED_DESC",null,null,"true").withEsports(esportsEnabled);
        return mapper.activeCompetitions(clock.instant().truncatedTo(ChronoUnit.MICROS),filter);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page discover(int page,int size,RecruitmentSearch filter) {
        filter=filter.withEsports(esportsEnabled);
        competitions.validateRecruitmentCategory(filter.categoryCode());
        if(page<1 || size<1 || size>50)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","页码从1开始，每页1至50条");
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var items=mapper.globalList(now,size,((long)page-1)*size,filter).stream().map(this::item).toList();
        return new Page(items,page,size,mapper.globalCount(now,filter));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(long scope,int page,int size,RecruitmentSearch filter) {
        filter=filter.withEsports(esportsEnabled);
        competitions.validateRecruitmentCategory(filter.categoryCode());
        if(page<1 || size<1 || size>50)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","页码从1开始，每页1至50条");
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var rules=competitions.publicRecruitmentRules(scope,now);
        if(rules==null)return new Page(List.of(),page,size,0);
        var items=mapper.list(scope,rules,now,size,((long)page-1)*size,filter).stream().map(this::item).toList();
        return new Page(items,page,size,mapper.count(scope,rules,now,filter));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Detail detail(long id) {
        var scope=mapper.scope(id);
        if(scope==null)throw missing();
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var rules=competitions.publicRecruitmentRules(scope,now);
        if(rules==null)throw missing();
        var row=mapper.detail(id,scope,rules,now);
        if(row==null)throw missing();
        var game=esportsEnabled?jobs.context(row.submissionId):null;
        var positions=snapshots.positions(row.submissionId).stream().map(p -> new Position(p.code(),p.title(),p.targetCount(),p.requirementsText(),
            snapshots.skills(row.submissionId,p.positionId()).stream().map(s -> new Skill(s.skillId(),s.name(),s.domain(),s.requiredLevel(),s.importance(),s.hardRequired())).toList(),game==null?null:jobs.submitted(row.submissionId,p.positionId()))).toList();
        return new Detail(item(row),row.captainPositionCode,positions,game);
    }

    private Item item(PublicRecruitmentRow r) {
        return new Item(Long.toString(r.id),Long.toString(r.scopeId),Long.toString(r.competitionRevisionId),r.recruitmentVersion,r.name,r.goal,r.capacity,r.memberCount,
            r.recruitmentDeadline,r.cooperationMode,r.cityText,r.approvedAt);
    }
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到当前可公开的招募");}
}
