package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.domain.TeamApplicationRow;
import com.competitionpartner.modules.team.domain.TeamRequestStatusFilter;
import com.competitionpartner.modules.team.domain.TeamInvitationDirection;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TeamInvitationMapper {
    String PARTICIPANT="SELECT r.*,p.code AS position_code,s.submitted_version AS recruitment_version,t.captain_id AS current_captain_id FROM team_requests r "
        +"JOIN teams t ON t.id=r.team_id JOIN team_submission_positions p ON p.submission_id=r.submission_id AND p.position_id=r.position_id "
        +"JOIN team_recruitment_submissions s ON s.id=r.submission_id WHERE r.request_type='INVITE' "
        +"AND (r.applicant_id=#{actor} OR r.recipient_id=#{actor} OR t.captain_id=#{actor}) ";
    @Select(PARTICIPANT+"AND r.id=#{id}")
    TeamApplicationRow read(@Param("actor") long actor,@Param("id") long id);
    @Select(PARTICIPANT+"AND r.id=#{id} FOR UPDATE")
    TeamApplicationRow lock(@Param("actor") long actor,@Param("id") long id);
    String DIRECTION=" AND (#{direction}='ALL' OR (#{direction}='RECEIVED' AND r.applicant_id=#{actor})"
        +" OR (#{direction}='SENT' AND r.recipient_id=#{actor}) OR (#{direction}='MANAGED' AND t.captain_id=#{actor})) ";
    @Select(PARTICIPANT+TeamApplicationMapper.FILTER+DIRECTION+"ORDER BY r.id DESC LIMIT #{size} OFFSET #{offset}")
    List<TeamApplicationRow> list(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset,
        @Param("filter") TeamRequestStatusFilter filter,@Param("now") Instant now,@Param("direction") TeamInvitationDirection direction);
    @Select("SELECT COUNT(*) FROM team_requests r JOIN teams t ON t.id=r.team_id WHERE r.request_type='INVITE' AND (r.applicant_id=#{actor} OR r.recipient_id=#{actor} OR t.captain_id=#{actor})"+TeamApplicationMapper.FILTER+DIRECTION)
    long count(@Param("actor") long actor,@Param("filter") TeamRequestStatusFilter filter,@Param("now") Instant now,@Param("direction") TeamInvitationDirection direction);
    @Insert("""
        INSERT INTO team_requests(team_id,scope_id,submission_id,applicant_id,recipient_id,position_id,request_type,message,eligibility_acknowledged,created_at,expires_at)
        VALUES(#{teamId},#{scopeId},#{submissionId},#{applicantId},#{recipientId},#{positionId},'INVITE',#{message},TRUE,#{createdAt},#{expiresAt})
        """)
    @Options(useGeneratedKeys=true,keyProperty="id") void create(TeamApplicationRow row);
    @Update("UPDATE team_requests SET state=#{state},version=version+1,closed_at=#{now},closed_by=#{actor},close_reason=#{reason} WHERE id=#{id} AND request_type='INVITE' AND state='PENDING' AND version=#{version}")
    int close(@Param("id") long id,@Param("version") long version,@Param("actor") long actor,@Param("state") String state,@Param("reason") String reason,@Param("now") Instant now);
}
