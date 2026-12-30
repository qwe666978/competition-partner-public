package com.competitionpartner.modules.competition.mapper;

import com.competitionpartner.modules.competition.domain.*;
import com.competitionpartner.modules.competition.dto.CompetitionLeadDtos.Event;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CompetitionLeadMapper {
    String QUEUE="submitter_id<>#{actor} AND (status='SUBMITTED' OR assignee_id=#{actor})";
    @Select("SELECT id FROM users WHERE id=#{actor} FOR UPDATE") Long lockSubmitter(long actor);
    @Insert("INSERT INTO competition_leads(submitter_id,source_url,source_host,note) VALUES(#{actor},#{url},#{host},#{note})")
    @Options(useGeneratedKeys=true,keyProperty="key.id")
    void create(@Param("key") InsertedId key,@Param("actor") long actor,@Param("url") String url,@Param("host") String host,@Param("note") String note);
    @Select("SELECT * FROM competition_leads WHERE id=#{id} FOR UPDATE") CompetitionLeadRow lock(long id);
    @Select("""
        SELECT l.*, EXISTS(SELECT 1 FROM competition_scopes c JOIN competition_revisions r ON r.id=c.approved_revision_id AND r.scope_id=c.id
          WHERE c.id=l.resolved_scope_id AND c.publication_status='PUBLISHED' AND r.review_status='APPROVED') AS resolved_available
        FROM competition_leads l WHERE l.id=#{id}
        """) CompetitionLeadRow detail(long id);
    @Select("SELECT id,source_host,status,version,created_at FROM competition_leads WHERE submitter_id=#{actor} ORDER BY id DESC LIMIT #{size} OFFSET #{offset}")
    List<CompetitionLeadRow> own(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM competition_leads WHERE submitter_id=#{actor}") long ownCount(long actor);
    @Select("SELECT id,source_host,status,version,created_at,assignee_id FROM competition_leads WHERE "+QUEUE+" ORDER BY id DESC LIMIT #{size} OFFSET #{offset}")
    List<CompetitionLeadRow> queue(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM competition_leads WHERE "+QUEUE) long queueCount(long actor);
    @Update("UPDATE competition_leads SET status='IN_REVIEW',version=version+1,assignee_id=#{actor},claimed_at=#{now} WHERE id=#{id} AND status='SUBMITTED' AND version=#{version}")
    int claim(@Param("id") long id,@Param("actor") long actor,@Param("version") long version,@Param("now") Instant now);
    @Update("UPDATE competition_leads SET status=#{status},version=version+1,resolved_scope_id=#{scope},resolution_note=#{note},resolved_at=#{now} WHERE id=#{id} AND status='IN_REVIEW' AND version=#{version} AND assignee_id=#{actor}")
    int decide(@Param("id") long id,@Param("actor") long actor,@Param("version") long version,@Param("status") String status,@Param("scope") Long scope,@Param("note") String note,@Param("now") Instant now);
    @Insert("INSERT INTO competition_lead_events(lead_id,actor_id,action,version) VALUES(#{id},#{actor},#{action},#{version})")
    void event(@Param("id") long id,@Param("actor") long actor,@Param("action") String action,@Param("version") long version);
    @Select("SELECT action,version,created_at FROM competition_lead_events WHERE lead_id=#{id} ORDER BY id")
    @ConstructorArgs({@Arg(column="action",javaType=String.class),@Arg(column="version",javaType=long.class),@Arg(column="created_at",javaType=Instant.class)})
    List<Event> events(long id);
}
