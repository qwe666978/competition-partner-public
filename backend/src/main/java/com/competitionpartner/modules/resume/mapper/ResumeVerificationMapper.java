package com.competitionpartner.modules.resume.mapper;

import com.competitionpartner.modules.resume.dto.ResumeVerificationDtos.Summary;
import java.time.Instant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ResumeVerificationMapper {
    record Stored(long version,long contentVersion,boolean enabled,Instant recordedAt,String requestId) {}
    record Command(String requestHash,long version,long contentVersion,boolean enabled,Instant recordedAt) {}
    @Select("SELECT version,revision_no AS content_version,enabled,recorded_at,request_id FROM experience_verification_settings WHERE experience_id=#{id}")
    Stored read(String id);
    @Insert("INSERT INTO experience_verification_settings(experience_id,owner_id,version,revision_no,enabled,policy_version,recorded_at,request_id) VALUES(#{id},#{owner},#{s.version},#{s.contentVersion},#{s.enabled},'RESUME_VERIFICATION_V1',#{s.recordedAt},#{s.requestId}) ON DUPLICATE KEY UPDATE version=#{s.version},revision_no=#{s.contentVersion},enabled=#{s.enabled},recorded_at=#{s.recordedAt},request_id=#{s.requestId}")
    void save(@Param("owner") long owner,@Param("id") String id,@Param("s") Stored settings);
    @Select("SELECT request_hash,result_version AS version,revision_no AS content_version,enabled,recorded_at FROM experience_verification_commands WHERE experience_id=#{id} AND request_key=#{key}")
    Command command(@Param("id") String id,@Param("key") String key);
    @Insert("INSERT INTO experience_verification_commands(experience_id,request_key,request_hash,result_version,revision_no,enabled,consent_accepted,policy_version,recorded_at,request_id) VALUES(#{id},#{key},#{hash},#{s.version},#{s.contentVersion},#{s.enabled},#{consent},'RESUME_VERIFICATION_V1',#{s.recordedAt},#{s.requestId})")
    void remember(@Param("id") String id,@Param("key") String key,@Param("hash") String hash,@Param("s") Stored settings,@Param("consent") boolean consent);

    String VALID="""
        FROM evidence_review_requests r JOIN evidence_review_decisions d ON d.request_id=r.id
          AND d.decision='APPROVED' AND d.source_type='MATERIAL_REVIEW'
          AND d.reviewer_id=r.reviewer_id AND d.request_version=r.version
        WHERE r.experience_id=#{id} AND r.revision_no=#{version} AND r.owner_id=#{owner}
          AND r.award_id IS NULL AND r.status='APPROVED' AND r.reviewer_id<>r.owner_id
        """;
    // uq_evidence_review_reserved allows only one APPROVED request per exact target/version.
    @Select("SELECT r.id "+VALID)
    String approved(@Param("owner") long owner,@Param("id") String id,@Param("version") long version);
    @Select("SELECT 'MATERIAL_REVIEW' AS source_type,'本版本所选材料经平台审核' AS statement "+VALID+" AND r.id=#{request}")
    Summary eligible(@Param("owner") long owner,@Param("id") String id,@Param("version") long version,@Param("request") String requestId);
}
