package com.competitionpartner.modules.review.mapper;
import com.competitionpartner.modules.review.dto.ReviewAppealDecisionDtos.View;
import java.time.Instant;
import org.apache.ibatis.annotations.*;
@Mapper
public interface ReviewAppealDecisionMapper {
 record Command(String appealId,String requestHash){}
 @Select("SELECT outcome,explanation,decided_at FROM review_appeal_decisions WHERE appeal_id=#{id}") View read(String id);
 @Select("""
    SELECT COALESCE(f.outcome,d.outcome) outcome,COALESCE(f.explanation,d.explanation) explanation,
           COALESCE(f.decided_at,d.decided_at) decided_at
    FROM review_appeal_decisions d LEFT JOIN review_reconsiderations f ON f.appeal_id=d.appeal_id
    WHERE d.appeal_id=#{id}
    """)
 View effective(String id);
 @Insert("INSERT INTO review_appeal_decisions(appeal_id,actor_id,policy_version,outcome,explanation,decided_at) VALUES(#{id},#{actor},'REVIEW_APPEAL_DECISION_V1',#{outcome},#{note},#{at})")
 void insert(@Param("id") String id,@Param("actor") long actor,@Param("outcome") String outcome,@Param("note") String note,@Param("at") Instant at);
 @Select("SELECT appeal_id,request_hash FROM review_appeal_decision_commands WHERE actor_id=#{actor} AND request_key=#{key}")
 Command replay(@Param("actor") long actor,@Param("key") String key);
 @Insert("INSERT INTO review_appeal_decision_commands(actor_id,request_key,appeal_id,request_hash) VALUES(#{actor},#{key},#{id},#{hash})")
 void remember(@Param("actor") long actor,@Param("key") String key,@Param("id") String id,@Param("hash") String hash);
 @Insert("INSERT INTO review_appeal_decision_audit(appeal_id,actor_id,recorded_at) VALUES(#{id},#{actor},#{at})")
 void audit(@Param("id") String id,@Param("actor") long actor,@Param("at") Instant at);
}
