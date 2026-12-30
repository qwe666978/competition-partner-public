package com.competitionpartner.modules.team.mapper;
import com.competitionpartner.modules.team.domain.RecruitmentSubmissionRow;
import com.competitionpartner.modules.team.dto.RecruitmentSubmissionDtos.Skill;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface RecruitmentSubmissionMapper {
 // 跟送审复制使用同一组技能和字典名称。岗位来自队长已获授权的工作稿。
 @Select("""
    SELECT CAST(s.skill_id AS CHAR) AS skill_id, k.name, k.domain,
           s.required_level, s.importance, s.hard_required
    FROM team_position_skills s JOIN skills k ON k.id=s.skill_id
    WHERE s.position_id=#{position} ORDER BY s.skill_id
    """)
 List<Skill> previewSkills(long position);
 @Select("SELECT * FROM team_recruitment_submissions WHERE team_id=#{team} AND id=#{id}") RecruitmentSubmissionRow read(@Param("team") long team,@Param("id") long id);
 @Select("SELECT * FROM team_recruitment_submissions WHERE team_id=#{team} ORDER BY id DESC LIMIT #{size} OFFSET #{offset}") List<RecruitmentSubmissionRow> list(@Param("team") long team,@Param("size") int size,@Param("offset") long offset);
 @Select("SELECT COUNT(*) FROM team_recruitment_submissions WHERE team_id=#{team}") long count(long team);
 @Select("SELECT id FROM team_recruitment_submissions WHERE team_id=#{team} AND state='PENDING'") Long pending(long team);
 @Insert("INSERT INTO team_recruitment_submissions(team_id,scope_id,competition_revision_id,submitted_version,submitted_by,name,goal,capacity,recruitment_deadline,cooperation_mode,city_text,captain_position_code,created_at) VALUES(#{teamId},#{scopeId},#{competitionRevisionId},#{submittedVersion},#{submittedBy},#{name},#{goal},#{capacity},#{recruitmentDeadline},#{cooperationMode},#{cityText},#{captainPositionCode},#{createdAt})")
 @Options(useGeneratedKeys=true,keyProperty="id") void insert(RecruitmentSubmissionRow row);
 @Insert("INSERT INTO team_submission_positions(submission_id,team_id,position_id,code,title,target_count,requirements_text) SELECT #{id},team_id,id,code,title,target_count,requirements_text FROM team_positions WHERE team_id=#{team} AND retired_at IS NULL AND draft_enabled=TRUE") void copyPositions(@Param("id") long id,@Param("team") long team);
 @Insert("INSERT INTO team_submission_skills(submission_id,position_id,skill_id,skill_name,skill_domain,required_level,importance,hard_required) SELECT #{id},p.id,s.skill_id,k.name,k.domain,s.required_level,s.importance,s.hard_required FROM team_positions p JOIN team_position_skills s ON s.position_id=p.id JOIN skills k ON k.id=s.skill_id WHERE p.team_id=#{team} AND p.retired_at IS NULL AND p.draft_enabled=TRUE") void copySkills(@Param("id") long id,@Param("team") long team);
 record PositionRow(long positionId,String code,String title,int targetCount,String requirementsText){}
 @Select("SELECT position_id,code,title,target_count,requirements_text FROM team_submission_positions WHERE submission_id=#{id} ORDER BY code") List<PositionRow> positions(long id);
 @Select("SELECT CAST(skill_id AS CHAR) AS skill_id,skill_name AS name,skill_domain AS domain,required_level,importance,hard_required FROM team_submission_skills WHERE submission_id=#{id} AND position_id=#{position} ORDER BY skill_id") List<Skill> skills(@Param("id") long id,@Param("position") long position);
 @Update("UPDATE team_recruitment_submissions SET state=#{state},closed_at=#{now},closed_by=#{actor},close_reason=#{reason} WHERE team_id=#{team} AND id=#{id} AND state='PENDING'") int close(@Param("team") long team,@Param("id") long id,@Param("state") String state,@Param("actor") long actor,@Param("reason") String reason,@Param("now") Instant now);
}
