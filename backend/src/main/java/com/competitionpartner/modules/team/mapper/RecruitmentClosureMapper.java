package com.competitionpartner.modules.team.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface RecruitmentClosureMapper {
    @Update("UPDATE teams SET recruitment_status='CLOSED',version=version+1 WHERE id=#{id} AND captain_id=#{actor} AND version=#{version} AND lifecycle='ACTIVE' AND recruitment_status='OPEN'")
    int close(@Param("id") long id,@Param("actor") long actor,@Param("version") long version);

    // The caller already holds scope and team locks, excluding all membership/request writers.
    @Select("""
        SELECT captain_id AS user_id FROM teams WHERE id=#{team}
        UNION SELECT user_id FROM active_memberships WHERE team_id=#{team}
        UNION SELECT applicant_id FROM team_requests WHERE team_id=#{team} AND state='PENDING'
        UNION SELECT recipient_id FROM team_requests WHERE team_id=#{team} AND state='PENDING'
        UNION SELECT claimed_by FROM team_recruitment_submissions WHERE team_id=#{team} AND state='PENDING' AND claimed_by IS NOT NULL
        ORDER BY user_id
        """)
    List<Long> recipients(long team);
}
