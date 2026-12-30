package com.competitionpartner.modules.team.mapper;
import com.competitionpartner.modules.team.domain.CaptainTransferRow;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface CaptainTransferMapper {
 @Update("UPDATE teams SET captain_id=#{toUserId},approved_submission_id=NULL,version=version+1 WHERE id=#{teamId} AND captain_id=#{fromUserId} AND version=#{expected} AND lifecycle='ACTIVE'")
 int changeCaptain(@Param("teamId") long team,@Param("fromUserId") long from,@Param("toUserId") long to,@Param("expected") long expected);
 @Update("UPDATE captain_transfers SET state='ACCEPTED',version=2,closed_at=#{now},closed_by=#{actor},close_reason=#{reason},accepted_team_version=#{teamVersion} WHERE id=#{id} AND state='PENDING' AND version=1 AND to_user_id=#{actor}")
 int accept(@Param("id") long id,@Param("actor") long actor,@Param("reason") String reason,@Param("teamVersion") long teamVersion,@Param("now") Instant now);
 @Select("SELECT * FROM captain_transfers WHERE id=#{id} AND (from_user_id=#{actor} OR to_user_id=#{actor})")
 CaptainTransferRow own(@Param("actor") long actor,@Param("id") long id);
 @Select("SELECT * FROM captain_transfers WHERE id=#{id} FOR UPDATE") CaptainTransferRow lock(long id);
 @Select("SELECT * FROM captain_transfers WHERE team_id=#{team} AND state='PENDING' FOR UPDATE") CaptainTransferRow pending(long team);
 @Select("SELECT * FROM captain_transfers WHERE from_user_id=#{actor} OR to_user_id=#{actor} ORDER BY id DESC LIMIT #{size} OFFSET #{offset}")
 List<CaptainTransferRow> list(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset);
 @Select("SELECT COUNT(*) FROM captain_transfers WHERE from_user_id=#{actor} OR to_user_id=#{actor}") long count(long actor);
 @Select("SELECT COUNT(*) FROM teams t JOIN active_memberships f ON f.team_id=t.id AND f.user_id=t.captain_id JOIN active_memberships r ON r.team_id=t.id WHERE t.id=#{teamId} AND t.lifecycle='ACTIVE' AND t.captain_id=#{fromUserId} AND f.membership_id=#{fromMembershipId} AND r.membership_id=#{toMembershipId} AND r.user_id=#{toUserId}") int valid(CaptainTransferRow row);
 @Insert("INSERT INTO captain_transfers(team_id,scope_id,from_user_id,to_user_id,from_membership_id,to_membership_id,team_version,message,created_at,expires_at) VALUES(#{teamId},#{scopeId},#{fromUserId},#{toUserId},#{fromMembershipId},#{toMembershipId},#{teamVersion},#{message},#{createdAt},#{expiresAt})")
 @Options(useGeneratedKeys=true,keyProperty="id") void create(CaptainTransferRow row);
 @Update("UPDATE captain_transfers SET state=#{state},version=2,closed_at=#{now},closed_by=#{actor},close_reason=#{reason} WHERE id=#{id} AND state='PENDING' AND version=1")
 int close(@Param("id") long id,@Param("state") String state,@Param("actor") long actor,@Param("reason") String reason,@Param("now") Instant now);
 @Insert("INSERT INTO captain_transfer_events(transfer_id,version,actor_id,action,reason,created_at) VALUES(#{id},#{version},#{actor},#{action},#{reason},#{now})")
 void event(@Param("id") long id,@Param("version") long version,@Param("actor") long actor,@Param("action") String action,@Param("reason") String reason,@Param("now") Instant now);
}
