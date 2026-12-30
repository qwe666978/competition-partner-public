package com.competitionpartner.modules.matching.mapper;

import com.competitionpartner.modules.team.mapper.PublicRecruitmentMapper;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface RecommendationPoolMapper {
    record Row(long teamId,long submissionId,long positionId,long recruitmentVersion,String code,String title,String name,
               String categoryCode,Instant verifiedAt,Instant publishedAt,Instant deadline) {}
    String FIELDS="SELECT t.id AS team_id,r.id AS submission_id,p.position_id,r.submitted_version AS recruitment_version,p.code,p.title,r.name,source.category_code,meta.source_verified_at AS verified_at,r.closed_at AS published_at,r.recruitment_deadline AS deadline ";
    String RELATION=PublicRecruitmentMapper.BASE+" JOIN ("+TeamCompetitionAccess.PUBLIC_RECRUITMENT_SOURCES+") source ON source.scope_id=r.scope_id "
        +" JOIN competition_revisions meta ON meta.id=source.revision_id JOIN team_submission_positions p ON p.submission_id=r.id WHERE "+PublicRecruitmentMapper.TEAM_VISIBLE
        +" AND r.competition_revision_id=source.revision_id AND r.capacity BETWEEN source.min_members AND source.max_members AND r.recruitment_deadline<=source.registration_closes_at ";
    @Select(FIELDS+RELATION+" AND source.category_code IN ('ACADEMIC','TECHNOLOGY','ENTREPRENEURSHIP','ARTS','SPORTS','ESPORTS') AND ((#{category} IS NULL AND source.category_code NOT IN ('SPORTS','ESPORTS')) OR source.category_code=#{category}) AND (#{scope} IS NULL OR source.scope_id=#{scope}) ORDER BY r.closed_at DESC,t.id,p.position_id LIMIT 501")
    List<Row> positions(@Param("now") Instant now,@Param("category") String category,@Param("scope") Long scope);
    @Select(FIELDS+RELATION+" AND t.id=#{team} AND p.code=#{code}")
    Row position(@Param("now") Instant now,@Param("team") long team,@Param("code") String code);
}
