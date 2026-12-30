package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.domain.TeamApplicationRow;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TeamJoinMapper {
    class Membership {
        public Long id;
        public long teamId,scopeId,userId,positionId;
        public Instant joinedAt;
    }
    @Select("SELECT COUNT(*) FROM active_memberships WHERE team_id=#{team}") int count(long team);
    @Insert("INSERT INTO team_memberships(team_id,scope_id,user_id,position_id,role_snapshot,joined_at) VALUES(#{teamId},#{scopeId},#{userId},#{positionId},'MEMBER',#{joinedAt})")
    @Options(useGeneratedKeys=true,keyProperty="id") void member(Membership row);
    @Insert("INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) VALUES(#{scopeId},#{userId},#{teamId},#{id})") void occupy(Membership row);
    @Update("UPDATE teams SET version=version+1 WHERE id=#{team} AND version=#{version} AND lifecycle='ACTIVE'")
    int advance(@Param("team") long team,@Param("version") long version);
    @Update("UPDATE team_requests SET state=#{state},version=2,closed_at=#{now},closed_by=#{actor},close_reason=#{reason},accepted_membership_id=#{membership} WHERE id=#{id} AND state='PENDING' AND version=1")
    int close(@Param("id") long id,@Param("state") String state,@Param("actor") long actor,@Param("reason") String reason,@Param("now") Instant now,@Param("membership") Long membership);
    @Select("SELECT r.*,t.captain_id AS current_captain_id FROM team_requests r JOIN teams t ON t.id=r.team_id WHERE r.scope_id=#{scope} AND r.applicant_id=#{user} AND r.state='PENDING' ORDER BY r.id FOR UPDATE")
    List<TeamApplicationRow> pending(@Param("scope") long scope,@Param("user") long user);
}
