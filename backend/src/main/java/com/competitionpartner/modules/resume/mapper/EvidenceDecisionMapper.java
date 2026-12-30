package com.competitionpartner.modules.resume.mapper;

import com.competitionpartner.modules.resume.dto.EvidenceDecisionDtos.*;
import java.time.Instant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface EvidenceDecisionMapper {
    @Select("SELECT decision,note,source_type,reviewed_at FROM evidence_review_decisions WHERE request_id=#{id}")
    Conclusion read(String id);

    @Update("UPDATE evidence_review_requests SET status=#{decision},version=version+1 WHERE id=#{id} AND status='PENDING' AND reviewer_id=#{actor} AND version=#{expected}")
    int close(@Param("id") String id, @Param("actor") long actor, @Param("expected") long expected, @Param("decision") String decision);

    @Insert("INSERT INTO evidence_review_decisions(request_id,reviewer_id,request_version,decision,note,source_type,reviewed_at) VALUES(#{id},#{actor},#{version},#{decision},#{note},'MATERIAL_REVIEW',#{now})")
    void insert(@Param("id") String id, @Param("actor") long actor, @Param("version") long version,
                @Param("decision") String decision, @Param("note") String note, @Param("now") Instant now);

    @Select("SELECT request_id,request_hash,result_version AS request_version,result_status AS status,recorded_at FROM evidence_decision_commands WHERE actor_id=#{actor} AND request_key=#{key}")
    Command receipt(@Param("actor") long actor, @Param("key") String key);

    @Insert("INSERT INTO evidence_decision_commands(actor_id,request_key,request_id,request_hash,result_version,result_status,recorded_at) VALUES(#{actor},#{key},#{r.requestId},#{hash},#{r.requestVersion},#{r.status},#{r.recordedAt})")
    void remember(@Param("actor") long actor, @Param("key") String key, @Param("hash") String hash, @Param("r") Receipt receipt);
}
