package com.competitionpartner.modules.resume.mapper;

import com.competitionpartner.modules.resume.dto.ExperienceLinkDtos.*;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

/** Resume-owned read projection of the caller's membership history. Never modifies teams. */
@Mapper
public interface ExperienceLinkMapper {
    String JOINS="FROM team_memberships m JOIN teams t ON t.id=m.team_id AND t.scope_id=m.scope_id JOIN competition_revisions r ON r.id=COALESCE(t.working_revision_id,t.creation_revision_id) AND r.scope_id=m.scope_id WHERE m.user_id=#{actor} AND r.review_status='APPROVED' ";
    String CANDIDATE="SELECT CAST(m.id AS CHAR) AS membership_id,CAST(m.team_id AS CHAR) AS team_id,CAST(m.scope_id AS CHAR) AS scope_id,CAST(r.id AS CHAR) AS competition_revision_id,r.title AS competition_title,r.category_code,m.joined_at,m.left_at AS left_at_snapshot ";
    @Select(CANDIDATE+JOINS+"AND m.id=#{membership}")
    Candidate candidate(@Param("actor") long actor,@Param("membership") long membership);
    @Select(CANDIDATE+JOINS+"AND r.category_code=#{category} ORDER BY m.id DESC LIMIT #{size} OFFSET #{offset}")
    List<Candidate> candidates(@Param("actor") long actor,@Param("category") String category,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) "+JOINS+"AND r.category_code=#{category}")
    long count(@Param("actor") long actor,@Param("category") String category);
    @Select("SELECT CAST(membership_id AS CHAR) AS membership_id,CAST(team_id AS CHAR) AS team_id,CAST(scope_id AS CHAR) AS scope_id,CAST(competition_revision_id AS CHAR) AS competition_revision_id,competition_title,category_code,joined_at,left_at_snapshot,linked_at,source_type FROM experience_revision_team_links WHERE experience_id=#{id} AND revision_no=#{version}")
    Link read(@Param("id") String id,@Param("version") long version);
    @Insert("INSERT INTO experience_revision_team_links(experience_id,revision_no,owner_id,membership_id,team_id,scope_id,competition_revision_id,competition_title,category_code,joined_at,left_at_snapshot,linked_at) VALUES(#{id},#{version},#{actor},#{c.membershipId},#{c.teamId},#{c.scopeId},#{c.competitionRevisionId},#{c.competitionTitle},#{c.categoryCode},#{c.joinedAt},#{c.leftAtSnapshot},#{now})")
    void insert(@Param("actor") long actor,@Param("id") String id,@Param("version") long version,@Param("c") Candidate candidate,@Param("now") Instant now);
    @Insert("INSERT INTO experience_revision_team_links SELECT experience_id,#{next},owner_id,membership_id,team_id,scope_id,competition_revision_id,competition_title,category_code,joined_at,left_at_snapshot,linked_at,source_type FROM experience_revision_team_links WHERE experience_id=#{id} AND revision_no=#{before}")
    void copy(@Param("id") String id,@Param("before") long before,@Param("next") long next);
}
