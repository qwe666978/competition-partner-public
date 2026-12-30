package com.competitionpartner.modules.matching.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;

/** Bounded internal matching facts; no profile names, contact details or private evidence. */
@Mapper
public interface MatchingPreparationMapper {
    record ApprovedReference(long submissionId,long recruitmentVersion) {}
    @Select("SELECT r.id AS submission_id,r.submitted_version AS recruitment_version FROM teams t JOIN team_recruitment_submissions r ON r.id=t.approved_submission_id AND r.team_id=t.id WHERE t.id=#{team} AND r.state='APPROVED'")
    ApprovedReference approvedReference(long team);
    record Account(long id,String status,String ageBand) {}
    record TeamState(long captainId,long version) {}
    record Member(long membershipId,long userId,String status,String ageBand) {}
    record SkillLevel(String id,int level) {}
    @Select("SELECT id,status,age_band FROM users WHERE id=#{actor}") Account account(long actor);
    @Select("SELECT captain_id,version FROM teams WHERE id=#{team}") TeamState team(long team);
    @Select("SELECT COUNT(*) FROM active_memberships WHERE scope_id=#{scope} AND user_id=#{actor}")
    int occupied(@Param("actor") long actor,@Param("scope") long scope);
    @Select("SELECT COUNT(*) FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id WHERE a.team_id=#{team} AND m.position_id=#{position} AND m.left_at IS NULL")
    int positionMembers(@Param("team") long team,@Param("position") long position);
    @Select("SELECT COUNT(*) FROM team_positions WHERE id=#{position} AND team_id=#{team} AND retired_at IS NULL")
    int livePosition(@Param("team") long team,@Param("position") long position);
    @Select("SELECT a.membership_id,a.user_id,u.status,u.age_band FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id AND m.left_at IS NULL JOIN users u ON u.id=a.user_id WHERE a.team_id=#{team} ORDER BY a.membership_id")
    List<Member> members(long team);
    @Select("SELECT version FROM user_match_preferences WHERE user_id=#{user}") Long profileVersion(long user);
    @Select("SELECT CAST(s.skill_id AS CHAR) AS id,s.level FROM user_skills s JOIN skills k ON k.id=s.skill_id AND k.enabled=TRUE WHERE s.user_id=#{user} ORDER BY s.skill_id")
    List<SkillLevel> levels(long user);
}
