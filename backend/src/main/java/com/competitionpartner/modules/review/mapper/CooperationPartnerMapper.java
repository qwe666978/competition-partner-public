package com.competitionpartner.modules.review.mapper;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CooperationPartnerMapper {
    // Both screens require positive overlap. Rejoining a team must not add another pair.
    String OVERLAP="""
        FROM team_memberships mine JOIN team_memberships other ON other.team_id=mine.team_id
        WHERE mine.user_id=#{actor} AND other.user_id<>#{actor}
          AND GREATEST(mine.joined_at,other.joined_at)
            < LEAST(COALESCE(mine.left_at,#{now}),COALESCE(other.left_at,#{now}),#{now})
        """;
    String MATCH=OVERLAP+" AND other.team_id=#{team} ";
    record PairIds(long teamId, long userId) {}
    @Select("SELECT DISTINCT other.team_id,other.user_id " + OVERLAP
          + " ORDER BY other.team_id DESC,other.user_id LIMIT #{size} OFFSET #{offset}")
    List<PairIds> directory(@Param("actor") long actor, @Param("now") Instant now,
                           @Param("size") int size, @Param("offset") long offset);
    @Select("SELECT COUNT(DISTINCT other.team_id,other.user_id) " + OVERLAP)
    long directoryCount(@Param("actor") long actor, @Param("now") Instant now);
    @Select("SELECT COUNT(*) FROM team_memberships WHERE team_id=#{team} AND user_id=#{actor}")
    int participant(@Param("actor") long actor,@Param("team") long team);
    @Select("SELECT DISTINCT other.user_id "+MATCH+" ORDER BY other.user_id LIMIT #{size} OFFSET #{offset}")
    List<Long> list(@Param("actor") long actor,@Param("team") long team,@Param("now") Instant now,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(DISTINCT other.user_id) "+MATCH)
    long count(@Param("actor") long actor,@Param("team") long team,@Param("now") Instant now);
}
