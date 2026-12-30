package com.competitionpartner.modules.team.mapper;
import com.competitionpartner.modules.team.dto.RecruitmentDtos.*;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface RecruitmentMapper {
 @Select("SELECT (SELECT COUNT(*) FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id LEFT JOIN team_positions p ON p.id=m.position_id AND p.team_id=a.team_id WHERE a.team_id=#{team} AND (m.left_at IS NOT NULL OR p.id IS NULL OR p.retired_at IS NOT NULL OR p.draft_enabled=FALSE)) + (SELECT COUNT(*) FROM team_positions p WHERE p.team_id=#{team} AND p.target_count<(SELECT COUNT(*) FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id WHERE a.team_id=#{team} AND m.position_id=p.id))")
 int memberProblems(long team);
 record PositionRow(long id,String code,String title,int targetCount,int memberCount,String requirementsText){}
 @Select("SELECT COUNT(*) FROM team_positions WHERE team_id=#{team} AND code=#{code} AND retired_at IS NOT NULL") int retiredCode(@Param("team") long team,@Param("code") String code);
 record Settings(String cooperationMode,String cityText,String captainPositionCode){}
 @Select("SELECT r.cooperation_mode,r.city_text,p.code AS captain_position_code FROM team_revisions r JOIN teams t ON t.id=r.team_id LEFT JOIN team_memberships m ON m.team_id=t.id AND m.user_id=t.captain_id AND m.left_at IS NULL LEFT JOIN team_positions p ON p.id=m.position_id WHERE r.team_id=#{id} AND r.revision_no=1") Settings settings(long id);
 String POSITION_FIELDS="""
    SELECT p.id,p.code,p.title,p.target_count,
      (SELECT COUNT(*) FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id
       WHERE a.team_id=p.team_id AND m.team_id=a.team_id AND m.position_id=p.id AND m.left_at IS NULL) AS member_count,
      p.requirements_text
    FROM team_positions p WHERE p.team_id=#{id} AND p.retired_at IS NULL
    """;
 @Select(POSITION_FIELDS+" AND p.draft_enabled=TRUE ORDER BY p.code") List<PositionRow> positions(long id);
 @Select(POSITION_FIELDS+" AND p.draft_enabled=FALSE ORDER BY p.code") List<PositionRow> omittedPositions(long id);
 @Select("SELECT skill_id,required_level,importance,hard_required FROM team_position_skills WHERE position_id=#{id} ORDER BY skill_id") List<Skill> skills(long id);
 @Select("SELECT COUNT(*) FROM skills WHERE id=#{id} AND enabled=TRUE") int enabledSkill(long id);
 @Select("SELECT COUNT(*) FROM team_memberships WHERE position_id=#{id}") int historicalReferences(long id);
 @Update("UPDATE team_revisions SET name=#{p.content.name},goal=#{p.content.goal},capacity=#{p.content.capacity},recruitment_deadline=#{p.content.recruitmentDeadline},cooperation_mode=#{p.cooperationMode},city_text=#{p.cityText} WHERE team_id=#{id} AND revision_no=1 AND review_status='DRAFT'") int save(@Param("id") long id,@Param("p") Save p);
 @Insert("INSERT INTO team_positions(team_id,code,title,target_count,requirements_text) VALUES(#{id},#{p.code},#{p.title},#{p.targetCount},#{p.requirementsText}) ON DUPLICATE KEY UPDATE title=#{p.title},target_count=#{p.targetCount},requirements_text=#{p.requirementsText},draft_enabled=TRUE") void position(@Param("id") long id,@Param("p") Position p);
 @Delete("DELETE FROM team_position_skills WHERE position_id=#{id}") void clearSkills(long id);
 @Insert("INSERT INTO team_position_skills(position_id,skill_id,required_level,importance,hard_required) VALUES(#{id},#{s.skillId},#{s.requiredLevel},#{s.importance},#{s.hardRequired})") void skill(@Param("id") long id,@Param("s") Skill s);
 @Update("UPDATE team_positions SET draft_enabled=FALSE WHERE id=#{id} AND retired_at IS NULL AND draft_enabled=TRUE") int omit(long id);
 @Update("UPDATE team_memberships SET position_id=#{position} WHERE team_id=#{id} AND user_id=#{actor} AND left_at IS NULL") int captain(@Param("id") long id,@Param("actor") long actor,@Param("position") long position);
 @Update("UPDATE teams SET version=version+1 WHERE id=#{id} AND version=#{version} AND lifecycle='ACTIVE'") int version(@Param("id") long id,@Param("version") long version);
 @Insert("INSERT INTO team_draft_events(team_id,version,actor_id) VALUES(#{id},#{version},#{actor})") void event(@Param("id") long id,@Param("version") long version,@Param("actor") long actor);
}
