package com.competitionpartner.modules.team.mapper;
import com.competitionpartner.modules.team.domain.TeamApplicationRow;
import com.competitionpartner.modules.team.domain.TeamRequestStatusFilter;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface TeamApplicationMapper {
    String FILTER=" AND (#{filter}='ALL' OR (#{filter}='PENDING' AND r.state='PENDING') "
        +"OR (#{filter}='OVERDUE' AND r.state='PENDING' AND r.expires_at <= #{now}) OR (#{filter}='CLOSED' AND r.state <> 'PENDING')) ";
    String CAPTAIN="SELECT r.*,p.code AS position_code,p.title AS position_title,s.submitted_version AS recruitment_version FROM team_requests r "
        +"JOIN teams t ON t.id=r.team_id JOIN team_submission_positions p ON p.submission_id=r.submission_id AND p.position_id=r.position_id "
        +"JOIN team_recruitment_submissions s ON s.id=r.submission_id WHERE r.request_type='APPLY' AND t.captain_id=#{actor} AND r.team_id=#{team} ";
    @Select(CAPTAIN+FILTER+"ORDER BY r.id DESC LIMIT #{size} OFFSET #{offset}")
    List<TeamApplicationRow> captainList(@Param("actor") long actor,@Param("team") long team,@Param("size") int size,@Param("offset") long offset,
        @Param("filter") TeamRequestStatusFilter filter,@Param("now") Instant now);
    @Select(CAPTAIN+"AND r.id=#{id}")
    TeamApplicationRow captainDetail(@Param("actor") long actor,@Param("team") long team,@Param("id") long id);
    @Select(CAPTAIN+"AND r.id=#{id} FOR UPDATE")
    TeamApplicationRow lockCaptain(@Param("actor") long actor,@Param("team") long team,@Param("id") long id);
    @Update("UPDATE team_requests r SET state='REJECTED',version=version+1,closed_at=#{now},closed_by=#{actor},close_reason=#{reason} WHERE r.id=#{id} AND r.request_type='APPLY' AND r.team_id=#{team} AND r.state='PENDING' AND r.version=#{version} AND EXISTS(SELECT 1 FROM teams t WHERE t.id=r.team_id AND t.captain_id=#{actor})")
    int reject(@Param("actor") long actor,@Param("team") long team,@Param("id") long id,@Param("version") long version,@Param("reason") String reason,@Param("now") Instant now);
    @Select("SELECT COUNT(*) FROM team_requests r JOIN teams t ON t.id=r.team_id WHERE r.request_type='APPLY' AND r.team_id=#{team} AND t.captain_id=#{actor}"+FILTER)
    long captainCount(@Param("actor") long actor,@Param("team") long team,@Param("filter") TeamRequestStatusFilter filter,@Param("now") Instant now);
    record TeamContext(long id,long scopeId,long captainId,String lifecycle,long version,Long approvedSubmissionId,String recruitmentStatus) {}
    String TEAM="SELECT id,scope_id,captain_id,lifecycle,version,approved_submission_id,recruitment_status FROM teams WHERE id=#{id}";
    @Select(TEAM) TeamContext context(long id);
    @Select(TEAM+" FOR UPDATE") TeamContext lockContext(long id);
    String OWN="SELECT r.*,p.code AS position_code,s.submitted_version AS recruitment_version FROM team_requests r "
        +"JOIN team_submission_positions p ON p.submission_id=r.submission_id AND p.position_id=r.position_id "
        +"JOIN team_recruitment_submissions s ON s.id=r.submission_id WHERE r.request_type='APPLY' AND r.applicant_id=#{actor} ";
    @Select(OWN+"AND r.id=#{id}") TeamApplicationRow own(@Param("actor") long actor,@Param("id") long id);
    @Select(OWN+"AND r.id=#{id} FOR UPDATE") TeamApplicationRow lockOwn(@Param("actor") long actor,@Param("id") long id);
    @Select(OWN+FILTER+"ORDER BY r.id DESC LIMIT #{size} OFFSET #{offset}")
    List<TeamApplicationRow> list(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset,
        @Param("filter") TeamRequestStatusFilter filter,@Param("now") Instant now);
    @Select("SELECT COUNT(*) FROM team_requests r WHERE r.request_type='APPLY' AND r.applicant_id=#{actor}"+FILTER)
    long count(@Param("actor") long actor,@Param("filter") TeamRequestStatusFilter filter,@Param("now") Instant now);
    @Select("SELECT COUNT(*) FROM pending_team_requests WHERE team_id=#{team} AND applicant_id=#{actor}")
    int pending(@Param("team") long team,@Param("actor") long actor);
    @Select("SELECT COUNT(*) FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id WHERE a.team_id=#{team} AND m.position_id=#{position} AND m.left_at IS NULL")
    int occupiedPosition(@Param("team") long team,@Param("position") long position);
    @Select("""
        SELECT COUNT(*) FROM team_submission_skills s WHERE s.submission_id=#{submission} AND s.position_id=#{position} AND s.hard_required=TRUE
        AND NOT EXISTS(SELECT 1 FROM user_skills u WHERE u.user_id=#{actor} AND u.skill_id=s.skill_id AND u.level>=s.required_level)
        """)
    int missingHardSkills(@Param("actor") long actor,@Param("submission") long submission,@Param("position") long position);
    @Insert("""
        INSERT INTO team_requests(team_id,scope_id,submission_id,applicant_id,recipient_id,position_id,message,eligibility_acknowledged,created_at,expires_at)
        VALUES(#{teamId},#{scopeId},#{submissionId},#{applicantId},#{recipientId},#{positionId},#{message},TRUE,#{createdAt},#{expiresAt})
        """)
    @Options(useGeneratedKeys=true,keyProperty="id") void create(TeamApplicationRow row);
    @Insert("INSERT INTO pending_team_requests(team_id,applicant_id,request_id) VALUES(#{teamId},#{applicantId},#{id})") void reservePending(TeamApplicationRow row);
    @Update("UPDATE team_requests SET state='WITHDRAWN',version=version+1,closed_at=#{now},closed_by=#{actor},close_reason=#{reason} WHERE id=#{id} AND request_type='APPLY' AND applicant_id=#{actor} AND state='PENDING' AND version=#{version}")
    int withdraw(@Param("actor") long actor,@Param("id") long id,@Param("version") long version,@Param("reason") String reason,@Param("now") Instant now);
    @Delete("DELETE FROM pending_team_requests WHERE request_id=#{id}") int releasePending(long id);
    @Insert("INSERT INTO team_request_events(request_id,version,actor_id,action,reason,created_at) VALUES(#{id},#{version},#{actor},#{action},#{reason},#{now})")
    void event(@Param("id") long id,@Param("version") long version,@Param("actor") long actor,@Param("action") String action,@Param("reason") String reason,@Param("now") Instant now);
}
