package com.competitionpartner.modules.team.mapper;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PositionRetirementMapper {
    @Select("SELECT COUNT(*) FROM team_submission_positions p JOIN team_recruitment_submissions s ON s.id=p.submission_id WHERE p.team_id=#{team} AND p.position_id=#{position} AND s.state='APPROVED'")
    int approvedReferences(@Param("team") long team,@Param("position") long position);
    @Select("""
        SELECT p.id FROM team_positions p WHERE p.team_id=#{team} AND p.retired_at IS NULL AND p.draft_enabled=FALSE
          AND NOT EXISTS(SELECT 1 FROM team_submission_positions s WHERE s.submission_id=#{submission} AND s.position_id=p.id)
        ORDER BY p.id
        """)
    List<Long> finalizable(@Param("team") long team,@Param("submission") long submission);
    @Update("""
        UPDATE team_positions p SET p.retired_at=#{now} WHERE p.id=#{position} AND p.retired_at IS NULL AND p.draft_enabled=FALSE
          AND NOT EXISTS(SELECT 1 FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id WHERE a.team_id=p.team_id AND m.position_id=p.id)
        """)
    int retire(@Param("position") long position,@Param("now") Instant now);
    @Insert("""
        INSERT INTO team_position_events(team_id,position_id,actor_id,team_version,action,submission_id,created_at)
        VALUES(#{team},#{position},#{actor},#{version},#{action},#{submission},#{now})
        """)
    void event(@Param("team") long team,@Param("position") long position,@Param("actor") long actor,
        @Param("version") long version,@Param("action") String action,@Param("submission") Long submission,@Param("now") Instant now);
}
