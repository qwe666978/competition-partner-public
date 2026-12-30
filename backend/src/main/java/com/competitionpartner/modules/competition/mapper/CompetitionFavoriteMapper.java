package com.competitionpartner.modules.competition.mapper;

import com.competitionpartner.modules.competition.domain.FavoriteRow;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CompetitionFavoriteMapper {
    @Select("""
        SELECT c.id,f.created_at AS favorited_at,r.id AS revision_id,r.revision_no,r.title,r.category_code,
          s.name AS series_name,s.organizer,e.edition_name,c.scope_name,r.registration_opens_at,r.registration_closes_at,
          r.event_progress,r.registration_suspension,r.source_verified_at,r.entry_mode,r.location_mode,r.location_text,
          r.min_members,r.max_members
        FROM competition_favorites f JOIN competition_scopes c ON c.id=f.scope_id
        LEFT JOIN competition_revisions r ON r.id=c.approved_revision_id AND r.scope_id=c.id
          AND r.review_status='APPROVED' AND c.publication_status='PUBLISHED'
        LEFT JOIN competition_events e ON e.id=c.event_id AND r.id IS NOT NULL
        LEFT JOIN competition_series s ON s.id=e.series_id
        WHERE f.user_id=#{actor} ORDER BY f.created_at DESC,f.scope_id DESC LIMIT #{size} OFFSET #{offset}
        """)
    List<FavoriteRow> list(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM competition_favorites WHERE user_id=#{actor}") long count(long actor);
    @Select("SELECT COUNT(*) FROM competition_favorites WHERE user_id=#{actor} AND scope_id=#{scope}")
    int contains(@Param("actor") long actor,@Param("scope") long scope);
    @Insert("INSERT INTO competition_favorites(user_id,scope_id) VALUES(#{actor},#{scope}) ON DUPLICATE KEY UPDATE scope_id=scope_id")
    void add(@Param("actor") long actor,@Param("scope") long scope);
    @Delete("DELETE FROM competition_favorites WHERE user_id=#{actor} AND scope_id=#{scope}")
    void remove(@Param("actor") long actor,@Param("scope") long scope);
}
