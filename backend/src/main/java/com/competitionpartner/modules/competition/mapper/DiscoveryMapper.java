package com.competitionpartner.modules.competition.mapper;

import com.competitionpartner.modules.competition.domain.CompetitionDraftRow;
import com.competitionpartner.modules.competition.dto.DiscoveryDtos.Filter;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface DiscoveryMapper {
    String FIELDS="""
        SELECT c.id,r.id AS revision_id,r.revision_no,r.title,r.category_code,s.name AS series_name,
          s.organizer,e.edition_name,c.scope_name,r.registration_opens_at,r.registration_closes_at,
          r.event_progress,r.registration_suspension,r.source_verified_at,r.entry_mode,r.location_mode,r.location_text,
          r.min_members,r.max_members
        """;
    String BASE="""
        FROM competition_scopes c JOIN competition_revisions r ON r.id=c.approved_revision_id AND r.scope_id=c.id
        JOIN competition_events e ON e.id=c.event_id JOIN competition_series s ON s.id=e.series_id
        """;
    String FILTERS="""
        WHERE c.publication_status='PUBLISHED' AND r.review_status='APPROVED'
        AND (#{f.esportsEnabled}=TRUE OR r.category_code&lt;&gt;'ESPORTS')
        <if test="f.qPattern != null">
          AND (r.title LIKE #{f.qPattern} ESCAPE '!' OR s.name LIKE #{f.qPattern} ESCAPE '!'
            OR s.organizer LIKE #{f.qPattern} ESCAPE '!' OR e.edition_name LIKE #{f.qPattern} ESCAPE '!'
            OR c.scope_name LIKE #{f.qPattern} ESCAPE '!' OR r.summary LIKE #{f.qPattern} ESCAPE '!')
        </if>
        <if test="f.categoryCode != null">AND r.category_code=#{f.categoryCode}</if>
        <if test="f.eventProgress != null">AND r.event_progress=#{f.eventProgress}</if>
        <if test="f.entryMode != null">AND r.entry_mode=#{f.entryMode}</if>
        <if test="f.locationMode != null">AND r.location_mode=#{f.locationMode}</if>
        <if test="f.locationPattern != null">AND r.location_text LIKE #{f.locationPattern} ESCAPE '!'</if>
        <if test="f.registrationStatus != null">
          AND (CASE WHEN r.registration_suspension='SUSPENDED' THEN 'SUSPENDED'
            WHEN r.registration_closes_at &lt;= #{now} THEN 'CLOSED'
            WHEN r.registration_opens_at IS NULL OR r.registration_closes_at IS NULL THEN 'UNKNOWN'
            WHEN r.registration_opens_at &gt; #{now} THEN 'NOT_OPEN' ELSE 'OPEN' END)=#{f.registrationStatus}
        </if>
        <if test="f.closesFrom != null">AND r.registration_closes_at &gt;= #{f.closesFrom}</if>
        <if test="f.closesBefore != null">AND r.registration_closes_at &lt; #{f.closesBefore}</if>
        """+"<if test='f.teamCreatable'>"+ModerationMapper.TEAM_CREATION_FILTER+"</if>";
    @Select("<script>"+FIELDS+BASE+FILTERS+"""
        ORDER BY <choose><when test="f.sort == 'DEADLINE_ASC'">
          r.registration_closes_at IS NULL,r.registration_closes_at ASC,c.id DESC
        </when><otherwise>r.source_verified_at DESC,c.id DESC</otherwise></choose>
        LIMIT #{size} OFFSET #{offset}</script>
        """)
    List<CompetitionDraftRow> list(@Param("f") Filter filter,@Param("now") Instant now,@Param("size") int size,@Param("offset") long offset);
    @Select("<script>SELECT COUNT(*) "+BASE+FILTERS+"</script>")
    long count(@Param("f") Filter filter,@Param("now") Instant now);
}
