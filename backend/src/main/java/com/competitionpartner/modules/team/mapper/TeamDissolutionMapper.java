package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.domain.TeamApplicationRow;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TeamDissolutionMapper {
    @Select("SELECT user_id FROM active_memberships WHERE team_id=#{team} ORDER BY user_id FOR UPDATE")
    List<Long> activeUsers(long team);

    @Select("SELECT r.*,t.captain_id AS current_captain_id FROM team_requests r JOIN teams t ON t.id=r.team_id WHERE r.team_id=#{team} AND r.state='PENDING' ORDER BY r.id FOR UPDATE")
    List<TeamApplicationRow> pendingRequests(long team);
}
