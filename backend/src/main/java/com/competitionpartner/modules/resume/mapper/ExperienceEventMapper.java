package com.competitionpartner.modules.resume.mapper;
import com.competitionpartner.modules.resume.dto.ExperienceEventDtos.*;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface ExperienceEventMapper {
    String PUBLIC="FROM competition_scopes c JOIN competition_revisions r ON r.id=c.approved_revision_id AND r.scope_id=c.id JOIN competition_events e ON e.id=c.event_id WHERE c.publication_status='PUBLISHED' AND r.review_status='APPROVED' ";
    String FIELDS="SELECT CAST(c.id AS CHAR) AS scope_id,CAST(r.id AS CHAR) AS competition_revision_id,r.title AS competition_title,r.category_code,e.edition_name,c.scope_name ";
    @Select("SELECT id FROM competition_scopes WHERE id=#{scope} FOR UPDATE") Long lockScope(long scope);
    @Select(FIELDS+PUBLIC+"AND c.id=#{scope}") Candidate source(long scope);
    @Select(FIELDS+PUBLIC+"AND r.category_code=#{category} AND (#{q} IS NULL OR r.title LIKE #{q} ESCAPE '!') ORDER BY c.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Candidate> candidates(@Param("category") String category,@Param("q") String pattern,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) "+PUBLIC+"AND r.category_code=#{category} AND (#{q} IS NULL OR r.title LIKE #{q} ESCAPE '!')")
    long count(@Param("category") String category,@Param("q") String pattern);
    @Select("SELECT CAST(scope_id AS CHAR) AS scope_id,CAST(competition_revision_id AS CHAR) AS competition_revision_id,competition_title,category_code,edition_name,scope_name,linked_at,reference_type FROM experience_revision_event_links WHERE experience_id=#{id} AND revision_no=#{version}")
    Reference read(@Param("id") String id,@Param("version") long version);
    @Insert("INSERT INTO experience_revision_event_links(experience_id,revision_no,owner_id,scope_id,competition_revision_id,competition_title,category_code,edition_name,scope_name,linked_at) VALUES(#{id},#{version},#{actor},#{c.scopeId},#{c.competitionRevisionId},#{c.competitionTitle},#{c.categoryCode},#{c.editionName},#{c.scopeName},#{now})")
    void insert(@Param("actor") long actor,@Param("id") String id,@Param("version") long version,@Param("c") Candidate candidate,@Param("now") Instant now);
    @Insert("INSERT INTO experience_revision_event_links SELECT experience_id,#{next},owner_id,scope_id,competition_revision_id,competition_title,category_code,edition_name,scope_name,linked_at,reference_type FROM experience_revision_event_links WHERE experience_id=#{id} AND revision_no=#{before}")
    void copy(@Param("id") String id,@Param("before") long before,@Param("next") long next);
}
