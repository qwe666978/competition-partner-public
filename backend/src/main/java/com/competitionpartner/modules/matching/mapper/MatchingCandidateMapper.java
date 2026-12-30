package com.competitionpartner.modules.matching.mapper;

import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.team.mapper.PublicRecruitmentMapper;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface MatchingCandidateMapper {
    record Row(long teamId,long submissionId,long positionId,long recruitmentVersion,String code,String title,String name,Instant orderTime) {}
    String QUERY="SELECT t.id AS team_id,r.id AS submission_id,p.position_id,r.submitted_version AS recruitment_version,p.code,p.title,r.name,"
        +"CASE WHEN #{sort}='DEADLINE_ASC' THEN r.recruitment_deadline ELSE r.closed_at END AS order_time "
        +PublicRecruitmentMapper.BASE+" JOIN ("+TeamCompetitionAccess.PUBLIC_RECRUITMENT_SOURCES+") source ON source.scope_id=r.scope_id "
        +" JOIN team_submission_positions p ON p.submission_id=r.id WHERE "+PublicRecruitmentMapper.TEAM_VISIBLE
        +" AND r.competition_revision_id=source.revision_id AND r.capacity BETWEEN source.min_members AND source.max_members AND r.recruitment_deadline<=source.registration_closes_at "
        +" AND source.category_code IN ('ACADEMIC','TECHNOLOGY','ENTREPRENEURSHIP','ARTS','SPORTS','ESPORTS') "
        +" AND ((#{category} IS NULL AND source.category_code NOT IN ('SPORTS','ESPORTS')) OR source.category_code=#{category}) ";
    @Select(QUERY+" AND (#{afterTime} IS NULL OR (CASE WHEN #{sort}='DEADLINE_ASC' THEN r.recruitment_deadline>#{afterTime} ELSE r.closed_at<#{afterTime} END) "
        +" OR ((CASE WHEN #{sort}='DEADLINE_ASC' THEN r.recruitment_deadline ELSE r.closed_at END)=#{afterTime} AND (r.id<#{afterSubmission} OR (r.id=#{afterSubmission} AND p.position_id<#{afterPosition})))) "
        +" ORDER BY CASE WHEN #{sort}='DEADLINE_ASC' THEN r.recruitment_deadline END ASC,CASE WHEN #{sort}='APPROVED_DESC' THEN r.closed_at END DESC,r.id DESC,p.position_id DESC LIMIT 51")
    List<Row> scan(@Param("now") Instant now,@Param("sort") String sort,@Param("category") String category,
        @Param("afterTime") Instant afterTime,@Param("afterSubmission") long afterSubmission,@Param("afterPosition") long afterPosition);
}
