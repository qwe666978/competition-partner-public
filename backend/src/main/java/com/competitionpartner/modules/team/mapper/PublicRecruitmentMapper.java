package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.competition.service.TeamCompetitionAccess.Rules;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.team.domain.PublicRecruitmentRow;
import com.competitionpartner.modules.team.dto.PublicRecruitmentDtos.ActiveCompetition;
import com.competitionpartner.modules.team.service.RecruitmentSearch;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PublicRecruitmentMapper {
    String MEMBER_COUNT="(SELECT COUNT(*) FROM active_memberships a WHERE a.team_id=t.id)";
    String FIELDS="SELECT t.id,r.scope_id,r.competition_revision_id,r.id AS submission_id,r.submitted_version AS recruitment_version,r.name,r.goal,r.capacity,"
        +"r.recruitment_deadline,r.cooperation_mode,r.city_text,r.captain_position_code,r.closed_at AS approved_at,"
        +MEMBER_COUNT+" AS member_count ";
    // All public paths and the count share this visibility predicate. No draft content is joined.
    String BASE="""
        FROM teams t JOIN team_recruitment_submissions r ON r.id=t.approved_submission_id AND r.team_id=t.id AND r.scope_id=t.scope_id
        JOIN users captain ON captain.id=t.captain_id AND captain.status='ACTIVE'
        """;
    String TEAM_VISIBLE="""
        t.lifecycle='ACTIVE' AND t.recruitment_status='OPEN' AND r.state='APPROVED'
          AND r.competition_revision_id=COALESCE(t.working_revision_id,t.creation_revision_id)
          AND r.recruitment_deadline>#{now}
          AND EXISTS(SELECT 1 FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id
            WHERE a.team_id=t.id AND a.user_id=t.captain_id AND m.left_at IS NULL)
          AND NOT EXISTS(SELECT 1 FROM team_recruitment_submissions pending WHERE pending.team_id=t.id AND pending.state='PENDING')
          AND EXISTS(SELECT 1 FROM team_submission_positions p WHERE p.submission_id=r.id AND p.code=r.captain_position_code)
          AND (SELECT SUM(p.target_count) FROM team_submission_positions p WHERE p.submission_id=r.id)=r.capacity
          AND NOT EXISTS(SELECT 1 FROM team_submission_skills s JOIN skills k ON k.id=s.skill_id WHERE s.submission_id=r.id AND k.enabled=FALSE)
        """+" AND "+MEMBER_COUNT+"<r.capacity ";
    String VISIBLE=BASE+"WHERE r.scope_id=#{scope} AND "+TEAM_VISIBLE
        +" AND r.competition_revision_id=#{rules.revision} AND r.capacity BETWEEN #{rules.minimum} AND #{rules.maximum}"
        +" AND r.recruitment_deadline<=#{rules.closesAt} ";
    String GLOBAL_VISIBLE=BASE+" JOIN ("+TeamCompetitionAccess.PUBLIC_RECRUITMENT_SOURCES+") source ON source.scope_id=r.scope_id "
        +" WHERE "+TEAM_VISIBLE+" AND r.competition_revision_id=source.revision_id"
        +" AND r.capacity BETWEEN source.min_members AND source.max_members AND r.recruitment_deadline<=source.registration_closes_at ";

    @Select("SELECT scope_id FROM teams WHERE id=#{id}") Long scope(long id);
    @Select(FIELDS+VISIBLE+"AND t.id=#{id}")
    PublicRecruitmentRow detail(@Param("id") long id,@Param("scope") long scope,@Param("rules") Rules rules,@Param("now") Instant now);
    String FILTER=" AND (#{filter.pattern} IS NULL OR r.name LIKE #{filter.pattern} ESCAPE '!' OR r.goal LIKE #{filter.pattern} ESCAPE '!')"
        +" AND (#{filter.cooperationMode} IS NULL OR r.cooperation_mode=#{filter.cooperationMode}) "
        +" AND ((#{filter.positionPattern} IS NULL AND #{filter.skillId} IS NULL AND #{filter.vacancyOnly}=FALSE) OR EXISTS(SELECT 1 FROM team_submission_positions searched_position"
        +" WHERE searched_position.submission_id=r.id AND (#{filter.positionPattern} IS NULL OR searched_position.title LIKE #{filter.positionPattern} ESCAPE '!')"
        +" AND (#{filter.vacancyOnly}=FALSE OR searched_position.target_count>(SELECT COUNT(*) FROM active_memberships occupied"
        +" JOIN team_memberships occupied_member ON occupied_member.id=occupied.membership_id WHERE occupied.team_id=t.id AND occupied_member.position_id=searched_position.position_id AND occupied_member.left_at IS NULL))"
        +" AND (#{filter.skillId} IS NULL OR EXISTS(SELECT 1 FROM team_submission_skills searched_skill JOIN skills enabled_skill ON enabled_skill.id=searched_skill.skill_id AND enabled_skill.enabled=TRUE"
        +" WHERE searched_skill.submission_id=r.id AND searched_skill.position_id=searched_position.position_id AND searched_skill.skill_id=#{filter.skillId})))) ";
    String ORDER="ORDER BY CASE WHEN #{filter.sort}='DEADLINE_ASC' THEN r.recruitment_deadline END ASC,"
        +"CASE WHEN #{filter.sort}='APPROVED_DESC' THEN r.closed_at END DESC,t.id DESC LIMIT #{size} OFFSET #{offset}";
    String SCOPED_CATEGORY=" AND (#{filter.esportsEnabled}=TRUE OR #{rules.categoryCode}<>'ESPORTS') AND (#{filter.categoryCode} IS NULL OR #{rules.categoryCode}=#{filter.categoryCode}) ";
    String GLOBAL_CATEGORY=" AND (#{filter.esportsEnabled}=TRUE OR source.category_code<>'ESPORTS') AND (#{filter.categoryCode} IS NULL OR source.category_code=#{filter.categoryCode}) ";
    @Select(FIELDS+VISIBLE+SCOPED_CATEGORY+FILTER+ORDER)
    List<PublicRecruitmentRow> list(@Param("scope") long scope,@Param("rules") Rules rules,@Param("now") Instant now,@Param("size") int size,@Param("offset") long offset,@Param("filter") RecruitmentSearch filter);
    @Select("SELECT COUNT(*) "+VISIBLE+SCOPED_CATEGORY+FILTER)
    long count(@Param("scope") long scope,@Param("rules") Rules rules,@Param("now") Instant now,@Param("filter") RecruitmentSearch filter);
    @Select(FIELDS+GLOBAL_VISIBLE+GLOBAL_CATEGORY+FILTER+ORDER)
    List<PublicRecruitmentRow> globalList(@Param("now") Instant now,@Param("size") int size,@Param("offset") long offset,@Param("filter") RecruitmentSearch filter);
    // 每队只计一次。和公开招募的“有空缺”筛选共用可见性、岗位余量和电竞开关。
    @Select("SELECT CAST(source.scope_id AS CHAR) AS scope_id,source.title,source.scope_name,source.category_code,COUNT(*) AS team_count "
        +GLOBAL_VISIBLE+GLOBAL_CATEGORY+FILTER
        +" GROUP BY source.scope_id,source.title,source.scope_name,source.category_code"
        +" ORDER BY team_count DESC,source.scope_id DESC LIMIT 3")
    List<ActiveCompetition> activeCompetitions(@Param("now") Instant now,@Param("filter") RecruitmentSearch filter);
    @Select("SELECT COUNT(*) "+GLOBAL_VISIBLE+GLOBAL_CATEGORY+FILTER)
    long globalCount(@Param("now") Instant now,@Param("filter") RecruitmentSearch filter);
}
