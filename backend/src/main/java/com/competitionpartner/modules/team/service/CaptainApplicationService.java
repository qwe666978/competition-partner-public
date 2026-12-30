package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.domain.TeamApplicationRow;
import com.competitionpartner.modules.team.domain.TeamRequestStatusFilter;
import com.competitionpartner.modules.team.dto.CaptainApplicationDtos.*;
import com.competitionpartner.modules.team.mapper.TeamApplicationMapper;
import com.competitionpartner.modules.team.mapper.TeamMapper;
import com.competitionpartner.modules.user.service.AccountService;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.team.mapper.PublicRecruitmentMapper;
import java.time.Clock;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** A dedicated captain projection; never expose the applicant's private account/profile DTO. */
@Service
@Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class CaptainApplicationService {
    private final AccountService accounts;
    private final TeamMapper teams;
    private final TeamApplicationMapper requests;
    private final Clock clock;
    private final TeamCompetitionAccess competitions;
    private final PublicRecruitmentMapper publicTeams;
    public CaptainApplicationService(AccountService accounts,TeamMapper teams,TeamApplicationMapper requests,Clock clock,
        TeamCompetitionAccess competitions,PublicRecruitmentMapper publicTeams) {
        this.accounts=accounts;this.teams=teams;this.requests=requests;this.clock=clock;
        this.competitions=competitions;this.publicTeams=publicTeams;
    }
    public Page list(long actor,long team,int page,int size,TeamRequestStatusFilter filter) {
        requireCaptain(actor,team);
        if(page<1 || size<1 || size>50)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","页码从1开始，每页1至50条");
        Instant now=clock.instant();
        return new Page(requests.captainList(actor,team,size,((long)page-1)*size,filter,now).stream().map(row->summary(row,now)).toList(),
            page,size,requests.captainCount(actor,team,filter,now));
    }
    public Detail detail(long actor,long team,long id) {
        requireCaptain(actor,team);
        var row=requests.captainDetail(actor,team,id);
        if(row==null)throw missing();
        Instant now=clock.instant();var rules=competitions.publicRecruitmentRules(row.scopeId,now);
        var visible=rules==null?null:publicTeams.detail(team,row.scopeId,rules,now);
        return new Detail(summary(row,now),row.message,row.closeReason,visible!=null && visible.submissionId==row.submissionId);
    }
    private void requireCaptain(long actor,long team) {
        accounts.me(actor);
        if(teams.own(actor,team)==null)throw missing();
    }
    private static Summary summary(TeamApplicationRow row,Instant now) {
        return new Summary(row.id.toString(),Long.toString(row.teamId),row.recruitmentVersion,row.positionCode,row.positionTitle,
            row.state,row.version,row.createdAt,row.expiresAt,!now.isBefore(row.expiresAt),row.closedAt);
    }
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问的团队申请记录");}
}
