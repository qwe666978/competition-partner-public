package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.domain.TeamMembershipRow;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TeamMembershipMapper {
    @Select("SELECT m.*,t.captain_id,t.creation_revision_id,t.lifecycle,t.version AS team_version FROM team_memberships m "
        + "JOIN teams t ON t.id=m.team_id WHERE m.id=#{id} AND m.team_id=#{team} AND t.captain_id=#{actor}")
    TeamMembershipRow captainTarget(@Param("actor") long actor, @Param("team") long team, @Param("id") long id);

    @Select("SELECT * FROM team_memberships WHERE id=#{id} AND team_id=#{team} FOR UPDATE")
    TeamMembershipRow lockTarget(@Param("team") long team, @Param("id") long id);

    @Update("UPDATE team_memberships SET left_at=#{now},end_action='REMOVED',end_reason=#{reason},removed_by=#{actor} "
        + "WHERE id=#{id} AND team_id=#{team} AND left_at IS NULL AND user_id<>#{actor} AND EXISTS(SELECT 1 FROM teams t WHERE t.id=#{team} AND t.captain_id=#{actor})")
    int remove(@Param("actor") long actor, @Param("team") long team, @Param("id") long id,
        @Param("now") Instant now, @Param("reason") String reason);
    String OWN = "SELECT m.*,t.captain_id,t.creation_revision_id,t.lifecycle,t.version AS team_version FROM team_memberships m "
        + "JOIN teams t ON t.id=m.team_id WHERE m.user_id=#{actor} ";

    @Select(OWN + "AND m.id=#{id}")
    TeamMembershipRow own(@Param("actor") long actor, @Param("id") long id);

    @Select(OWN + "ORDER BY m.id DESC LIMIT #{size} OFFSET #{offset}")
    List<TeamMembershipRow> list(@Param("actor") long actor, @Param("size") int size, @Param("offset") long offset);

    @Select("SELECT COUNT(*) FROM team_memberships WHERE user_id=#{actor}")
    long count(long actor);

    @Select("SELECT m.*,t.captain_id,t.lifecycle,t.version AS team_version FROM active_memberships a "
        + "JOIN team_memberships m ON m.id=a.membership_id JOIN teams t ON t.id=a.team_id "
        + "WHERE a.team_id=#{team} AND a.user_id=#{actor} AND m.left_at IS NULL")
    TeamMembershipRow viewer(@Param("actor") long actor, @Param("team") long team);

    @Select("SELECT m.id,m.user_id,m.position_id,m.joined_at,p.nickname,t.captain_id "
        + "FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id "
        + "JOIN teams t ON t.id=a.team_id JOIN user_profiles p ON p.user_id=a.user_id "
        + "WHERE a.team_id=#{team} AND m.left_at IS NULL ORDER BY (a.user_id=t.captain_id) DESC,m.id "
        + "LIMIT #{size} OFFSET #{offset}")
    List<TeamMembershipRow> roster(@Param("team") long team, @Param("size") int size, @Param("offset") long offset);

    @Select("SELECT COUNT(*) FROM active_memberships WHERE team_id=#{team}")
    long rosterCount(long team);

    @Select("SELECT * FROM team_memberships WHERE id=#{id} AND user_id=#{actor} FOR UPDATE")
    TeamMembershipRow lockOwn(@Param("actor") long actor, @Param("id") long id);

    @Delete("DELETE FROM active_memberships WHERE membership_id=#{id} AND user_id=#{actor} AND team_id=#{team}")
    int release(@Param("actor") long actor, @Param("team") long team, @Param("id") long id);

    @Update("UPDATE team_memberships SET left_at=#{now},end_action='EXITED',end_reason=#{reason} "
        + "WHERE id=#{id} AND user_id=#{actor} AND left_at IS NULL AND NOT EXISTS(SELECT 1 FROM teams t WHERE t.id=team_memberships.team_id AND t.captain_id=#{actor})")
    int exit(@Param("actor") long actor, @Param("id") long id, @Param("now") Instant now, @Param("reason") String reason);
}
