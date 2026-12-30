package com.competitionpartner.modules.competition.mapper;

import com.competitionpartner.modules.competition.domain.CompetitionDraftRow;
import com.competitionpartner.modules.competition.domain.InsertedId;
import com.competitionpartner.modules.competition.dto.CompetitionDraftDtos.*;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CompetitionDraftMapper {
    String JOINS="""
        FROM competition_scopes c
        JOIN competition_events e ON e.id=c.event_id
        JOIN competition_series s ON s.id=e.series_id
        JOIN competition_revisions r ON r.scope_id=c.id AND r.id=c.current_revision_id
        """;
    String FIELDS="""
        SELECT c.id,s.id AS series_id,e.id AS event_id,r.id AS revision_id,r.revision_no,
          c.owner_user_id,c.current_revision_id,c.approved_revision_id,r.submitted_at,r.review_note,
          s.name AS series_name,s.organizer,e.edition_code,e.edition_name,c.scope_code,c.scope_name,
          r.version,r.review_status,c.publication_status,r.title,r.category_code,r.summary,r.eligibility_text,
          r.entry_mode,r.min_members,r.max_members,r.location_mode,r.location_text,
          r.event_progress,r.registration_suspension,r.registration_opens_at,r.registration_closes_at,r.starts_at,r.ends_at,r.time_zone,
          r.source_observed_at,r.source_verified_at,r.updated_at,
          a.url AS announcement_url,a.target_host AS announcement_host,
          b.url AS registration_url,b.target_host AS registration_host
        """;
    @Select("SELECT code,name FROM categories WHERE enabled=TRUE ORDER BY sort_order,code")
    @ConstructorArgs({@Arg(column="code",javaType=String.class),@Arg(column="name",javaType=String.class)})
    List<Category> categories();
    @Select("SELECT COUNT(*) FROM categories WHERE code=#{code} AND enabled=TRUE")
    int enabledCategory(String code);
    @Insert("""
        INSERT INTO competition_series(owner_user_id,name,organizer) VALUES(#{owner},#{i.seriesName},#{i.organizer})
        ON DUPLICATE KEY UPDATE id=id
        """)
    void ensureSeries(@Param("owner") long owner,@Param("i") Identity identity);
    // Current reads after unique-key upserts remain correct even if a previous consistent read used an older RR snapshot.
    @Select("""
        SELECT id FROM competition_series WHERE owner_user_id=#{owner} AND name=#{i.seriesName} AND organizer=#{i.organizer} FOR UPDATE
        """)
    long lockSeries(@Param("owner") long owner,@Param("i") Identity identity);
    @Insert("""
        INSERT INTO competition_events(series_id,owner_user_id,edition_code,edition_name)
        VALUES(#{series},#{owner},#{i.editionCode},#{i.editionName}) ON DUPLICATE KEY UPDATE id=id
        """)
    void ensureEvent(@Param("series") long series,@Param("owner") long owner,@Param("i") Identity identity);
    record EventIdentity(long id,String editionName) {}
    @Select("SELECT id,edition_name FROM competition_events WHERE series_id=#{series} AND edition_code=#{code} FOR UPDATE")
    @ConstructorArgs({@Arg(column="id",javaType=long.class),@Arg(column="edition_name",javaType=String.class)})
    EventIdentity lockEvent(@Param("series") long series,@Param("code") String code);
    @Insert("""
        INSERT INTO competition_scopes(event_id,owner_user_id,scope_code,scope_name)
        VALUES(#{event},#{owner},#{i.scopeCode},#{i.scopeName})
        """)
    @Options(useGeneratedKeys=true,keyProperty="key.id")
    void insertScope(@Param("key") InsertedId key,@Param("event") long event,@Param("owner") long owner,@Param("i") Identity identity);
    @Insert("""
        INSERT INTO competition_revisions(scope_id,submitted_by,title,category_code,summary,eligibility_text,
          entry_mode,min_members,max_members,location_mode,location_text,registration_opens_at,registration_closes_at,
          starts_at,ends_at,time_zone,source_observed_at,registration_suspension,event_progress)
        VALUES(#{scope},#{owner},#{p.title},#{p.categoryCode},#{p.summary},#{p.eligibilityText},
          #{p.entryMode},#{p.minMembers},#{p.maxMembers},#{p.locationMode},#{p.locationText},
          #{p.registrationOpensAt},#{p.registrationClosesAt},#{p.startsAt},#{p.endsAt},#{p.timeZone},#{p.sourceObservedAt},COALESCE(#{p.registrationSuspension},'UNREPORTED'),COALESCE(#{p.eventProgress},'UNREPORTED'))
        """)
    @Options(useGeneratedKeys=true,keyProperty="key.id")
    void insertRevision(@Param("key") InsertedId key,@Param("scope") long scope,@Param("owner") long owner,@Param("p") Content content);
    @Select(FIELDS+JOINS+"""
        LEFT JOIN competition_links a ON a.revision_id=r.id AND a.link_type='ANNOUNCEMENT'
        LEFT JOIN competition_links b ON b.revision_id=r.id AND b.link_type='REGISTRATION'
        WHERE c.id=#{id} AND c.owner_user_id=#{owner}
        """)
    CompetitionDraftRow own(@Param("owner") long owner,@Param("id") long id);
    @Select(FIELDS+JOINS+"""
        LEFT JOIN competition_links a ON a.revision_id=r.id AND a.link_type='ANNOUNCEMENT'
        LEFT JOIN competition_links b ON b.revision_id=r.id AND b.link_type='REGISTRATION'
        WHERE c.id=#{id} AND c.owner_user_id=#{owner} FOR UPDATE
        """)
    CompetitionDraftRow ownCurrent(@Param("owner") long owner,@Param("id") long id);
    @Select("""
        SELECT c.id,r.id AS revision_id,r.revision_no,r.version,r.title,s.name AS series_name,e.edition_name,c.scope_name,
          r.category_code,r.review_status,c.publication_status,r.updated_at
        """+JOINS+"WHERE c.owner_user_id=#{owner} ORDER BY r.updated_at DESC,c.id DESC LIMIT #{size} OFFSET #{offset}")
    List<CompetitionDraftRow> list(@Param("owner") long owner,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) "+JOINS+"WHERE c.owner_user_id=#{owner}")
    long count(long owner);
    @Select("SELECT id FROM competition_scopes WHERE id=#{id} AND owner_user_id=#{owner} FOR UPDATE")
    Long lockOwnScope(@Param("owner") long owner,@Param("id") long id);
    @Update("UPDATE competition_scopes SET current_revision_id=#{revision} WHERE id=#{scope}")
    void setCurrent(@Param("scope") long scope,@Param("revision") long revision);
    @Update("""
        UPDATE competition_revisions SET title=#{p.title},category_code=#{p.categoryCode},summary=#{p.summary},
          eligibility_text=#{p.eligibilityText},entry_mode=#{p.entryMode},min_members=#{p.minMembers},max_members=#{p.maxMembers},
          location_mode=#{p.locationMode},location_text=#{p.locationText},registration_opens_at=#{p.registrationOpensAt},
          registration_closes_at=#{p.registrationClosesAt},starts_at=#{p.startsAt},ends_at=#{p.endsAt},
          event_progress=COALESCE(#{p.eventProgress},event_progress),registration_suspension=COALESCE(#{p.registrationSuspension},registration_suspension),time_zone=#{p.timeZone},source_observed_at=#{p.sourceObservedAt},version=version+1,updated_at=CURRENT_TIMESTAMP(6)
        WHERE id=#{revision} AND submitted_by=#{owner} AND review_status='DRAFT' AND version=#{version}
        """)
    int update(@Param("revision") long revision,@Param("owner") long owner,@Param("version") long version,@Param("p") Content content);
    @Select("SELECT review_status FROM competition_revisions WHERE id=#{revision} AND submitted_by=#{owner} FOR UPDATE")
    String lockReviewStatus(@Param("revision") long revision,@Param("owner") long owner);
    @Delete("DELETE FROM competition_links WHERE revision_id=#{revision}")
    void deleteLinks(long revision);
    @Insert("INSERT INTO competition_links(revision_id,link_type,url,target_host) VALUES(#{revision},#{type},#{url},#{host})")
    void insertLink(@Param("revision") long revision,@Param("type") String type,@Param("url") String url,@Param("host") String host);
}
