package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.domain.TeamRow;
import com.competitionpartner.modules.team.dto.TeamDtos.Create;
import com.competitionpartner.modules.competition.domain.IdempotencyRow;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TeamMapper {
    String READ="SELECT t.*,(SELECT c.category_code FROM competition_revisions c WHERE c.id=COALESCE(t.working_revision_id,t.creation_revision_id)) AS category_code,r.name,r.goal,r.capacity,r.recruitment_deadline,CASE WHEN EXISTS(SELECT 1 FROM team_recruitment_submissions q WHERE q.team_id=t.id AND q.state='PENDING') THEN 'PENDING' WHEN t.lifecycle='ACTIVE' AND t.recruitment_edit_base_id=t.approved_submission_id THEN 'DRAFT' WHEN t.approved_submission_id IS NOT NULL THEN 'APPROVED' ELSE r.review_status END AS review_status,(SELECT COUNT(*) FROM active_memberships a WHERE a.team_id=t.id) AS member_count FROM teams t JOIN team_revisions r ON r.team_id=t.id AND r.revision_no=1 ";
    @Select(READ+"WHERE t.id=#{id} AND t.captain_id=#{actor}") TeamRow own(@Param("actor") long actor,@Param("id") long id);
    @Select("SELECT id,scope_id,captain_id,creation_revision_id,working_revision_id,version,lifecycle,recruitment_status FROM teams WHERE id=#{id} AND captain_id=#{actor} FOR UPDATE") TeamRow lock(@Param("actor") long actor,@Param("id") long id);
    @Select("SELECT id FROM users WHERE id=#{actor} AND status='ACTIVE' FOR UPDATE") Long lockUser(long actor);
    @Select(READ+"WHERE t.captain_id=#{actor} ORDER BY t.id DESC LIMIT #{size} OFFSET #{offset}") List<TeamRow> list(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM teams WHERE captain_id=#{actor}") long count(long actor);
    @Select("SELECT COUNT(*) FROM active_memberships WHERE scope_id=#{scope} AND user_id=#{actor}") int occupied(@Param("scope") long scope,@Param("actor") long actor);
    @Insert("INSERT INTO teams(scope_id,captain_id,creation_revision_id,working_revision_id) VALUES(#{scopeId},#{captainId},#{creationRevisionId},#{creationRevisionId})")
    @Options(useGeneratedKeys=true,keyProperty="id") void create(TeamRow row);
    @Insert("INSERT INTO team_revisions(team_id,name,goal,capacity,recruitment_deadline,eligibility_acknowledged) VALUES(#{id},#{p.name},#{p.goal},#{p.capacity},#{p.recruitmentDeadline},TRUE)") void revision(@Param("id") long id,@Param("p") Create input);
    @Insert("INSERT INTO team_memberships(team_id,scope_id,user_id,role_snapshot,joined_at) VALUES(#{id},#{scopeId},#{captainId},'CAPTAIN',#{now})") void member(@Param("id") long id,@Param("scopeId") long scope,@Param("captainId") long actor,@Param("now") Instant now);
    @Insert("INSERT INTO active_memberships(scope_id,user_id,team_id,membership_id) SELECT scope_id,user_id,team_id,id FROM team_memberships WHERE team_id=#{id} AND left_at IS NULL") void occupy(long id);
    @Update("UPDATE teams SET lifecycle=#{lifecycle},recruitment_status='CLOSED',version=version+1,ended_at=#{now},end_reason=#{reason} WHERE id=#{id} AND lifecycle='ACTIVE' AND version=#{version}") int endTeam(@Param("id") long id,@Param("version") long version,@Param("now") Instant now,@Param("reason") String reason,@Param("lifecycle") String lifecycle);
    @Delete("DELETE FROM active_memberships WHERE team_id=#{id}") int release(long id);
    @Update("UPDATE team_memberships SET left_at=#{now},end_action='ENDED',end_reason=#{reason} WHERE team_id=#{id} AND left_at IS NULL") int endMember(@Param("id") long id,@Param("now") Instant now,@Param("reason") String reason);
    @Insert("INSERT INTO team_events(team_id,actor_id,action,version,reason) VALUES(#{id},#{actor},#{action},#{version},#{reason})") void event(@Param("id") long id,@Param("actor") long actor,@Param("action") String action,@Param("version") long version,@Param("reason") String reason);
    @Select("SELECT request_hash,response_json FROM business_idempotency WHERE actor_user_id=#{actor} AND operation=#{operation} AND target_id=#{target} AND idempotency_key=#{key}") IdempotencyRow replay(@Param("actor") long actor,@Param("operation") String operation,@Param("target") long target,@Param("key") String key);
    @Insert("INSERT INTO business_idempotency(actor_user_id,operation,target_id,idempotency_key,request_hash,response_json) VALUES(#{actor},#{operation},#{target},#{key},#{hash},#{response})") void remember(@Param("actor") long actor,@Param("operation") String operation,@Param("target") long target,@Param("key") String key,@Param("hash") String hash,@Param("response") String response);
}
