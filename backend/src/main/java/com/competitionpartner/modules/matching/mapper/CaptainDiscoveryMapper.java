package com.competitionpartner.modules.matching.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;

/** Only eligibility flags and stable IDs; deliberately never selects profile text or matching traits. */
@Mapper
public interface CaptainDiscoveryMapper {
    String ELIGIBLE="""
        FROM users u JOIN user_profiles p ON p.user_id=u.id
        WHERE u.status='ACTIVE' AND u.age_band='ADULT'
          AND p.discoverable=TRUE AND p.team_invitations_enabled=TRUE AND u.id<>#{captain}
          AND NOT EXISTS(SELECT 1 FROM active_memberships m WHERE m.scope_id=#{scope} AND m.user_id=u.id)
          AND NOT EXISTS(SELECT 1 FROM user_blocks b WHERE
            (b.owner_user_id=#{captain} AND b.target_user_id=u.id) OR
            (b.owner_user_id=u.id AND b.target_user_id=#{captain}))
        """;

    @Select("SELECT u.id "+ELIGIBLE+" AND (#{after} IS NULL OR u.id>#{after}) ORDER BY u.id LIMIT 21")
    List<Long> scan(@Param("captain") long captain,@Param("scope") long scope,@Param("after") Long after);
    @Select("SELECT u.id "+ELIGIBLE+" AND (#{candidate} IS NULL OR u.id=#{candidate}) ORDER BY u.id LIMIT 501")
    List<Long> pool(@Param("captain") long captain,@Param("scope") long scope,@Param("candidate") Long candidate);
}
