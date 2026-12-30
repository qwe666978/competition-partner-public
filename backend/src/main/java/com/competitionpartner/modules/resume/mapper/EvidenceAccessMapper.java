package com.competitionpartner.modules.resume.mapper;
import com.competitionpartner.modules.resume.dto.EvidenceAccessDtos.*;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface EvidenceAccessMapper {
 record Locked(String id,String experienceId,long contentVersion,long ownerId,String awardId,String status,long version,Long reviewerId,Instant consentedAt,Instant claimedAt){}
 record Command(String requestId,String requestHash,long resultVersion,Instant recordedAt){}
 @Select("SELECT owner_id FROM evidence_review_requests WHERE id=#{id}") Long owner(String id);
 @Select("SELECT id,experience_id,revision_no AS content_version,owner_id,award_id,status,version,reviewer_id,consented_at,claimed_at FROM evidence_review_requests WHERE id=#{id} FOR UPDATE")
 @Options(useCache=false,flushCache=Options.FlushCachePolicy.TRUE) Locked lock(String id);
 @Select("SELECT COUNT(*) FROM user_roles WHERE user_id=#{actor} AND role IN ('MODERATOR','ADMIN')")
 @Options(useCache=false,flushCache=Options.FlushCachePolicy.TRUE) int role(long actor);
 String WHERE=" FROM evidence_review_requests r JOIN users u ON u.id=r.owner_id WHERE r.status='PENDING' AND u.status='ACTIVE' AND r.owner_id<>#{actor} AND ((#{mine}=TRUE AND r.reviewer_id=#{actor}) OR (#{mine}=FALSE AND r.reviewer_id IS NULL))";
 @Select("SELECT r.id,r.revision_no AS content_version,IF(r.award_id IS NULL,'EXPERIENCE','AWARD') AS target_kind,r.version AS request_version,r.consented_at,(r.reviewer_id IS NOT NULL) AS claimed"+WHERE+" ORDER BY r.consented_at,r.id LIMIT #{size} OFFSET #{offset}")
 List<Task> list(@Param("actor") long actor,@Param("mine") boolean mine,@Param("size") int size,@Param("offset") long offset);
 @Select("SELECT COUNT(*)"+WHERE) long count(@Param("actor") long actor,@Param("mine") boolean mine);
 @Update("UPDATE evidence_review_requests SET reviewer_id=#{actor},claimed_at=#{now},version=version+1 WHERE id=#{id} AND status='PENDING' AND reviewer_id IS NULL AND version=#{version} AND owner_id<>#{actor}")
 int claim(@Param("id") String id,@Param("actor") long actor,@Param("version") long version,@Param("now") Instant now);
 @Select("SELECT request_id,request_hash,result_version,recorded_at FROM evidence_reviewer_commands WHERE actor_id=#{actor} AND request_key=#{key}")
 Command receipt(@Param("actor") long actor,@Param("key") String key);
 @Insert("INSERT INTO evidence_reviewer_commands(actor_id,request_key,request_id,request_hash,result_version,recorded_at) VALUES(#{actor},#{key},#{r.requestId},#{hash},#{r.requestVersion},#{r.claimedAt})")
 void remember(@Param("actor") long actor,@Param("key") String key,@Param("hash") String hash,@Param("r") Receipt receipt);
 @Insert("INSERT INTO evidence_review_access_audit(request_id,actor_id,action,file_id,recorded_at) VALUES(#{id},#{actor},#{action},#{file},#{now})")
 void audit(@Param("id") String id,@Param("actor") long actor,@Param("action") String action,@Param("file") String file,@Param("now") Instant now);
}
