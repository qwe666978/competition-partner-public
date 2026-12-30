package com.competitionpartner.modules.resume.mapper;
import com.competitionpartner.modules.resume.dto.AwardVerificationDtos.Summary;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface AwardVerificationMapper {
    record Settings(long version,long contentVersion,int selectedCount,Instant recordedAt){}
    record Item(String awardId,String requestId){}
    record Command(String requestHash,long version,long contentVersion,int selectedCount,Instant recordedAt){}
    @Select("SELECT version,revision_no AS content_version,selected_count,recorded_at FROM experience_award_verification_settings WHERE experience_id=#{id}") Settings read(String id);
    @Select("SELECT award_id,request_id FROM experience_award_verification_items WHERE experience_id=#{id} ORDER BY award_id") List<Item> items(String id);
    @Select("SELECT request_hash,result_version AS version,revision_no AS content_version,selected_count,recorded_at FROM experience_award_verification_commands WHERE experience_id=#{id} AND request_key=#{key}") Command command(@Param("id") String id,@Param("key") String key);
    @Delete("DELETE FROM experience_award_verification_items WHERE experience_id=#{id}") void clear(String id);
    @Insert("INSERT INTO experience_award_verification_settings(experience_id,owner_id,version,revision_no,selected_count,policy_version,recorded_at) VALUES(#{id},#{owner},#{s.version},#{s.contentVersion},#{s.selectedCount},'AWARD_VERIFICATION_V1',#{s.recordedAt}) ON DUPLICATE KEY UPDATE version=#{s.version},revision_no=#{s.contentVersion},selected_count=#{s.selectedCount},recorded_at=#{s.recordedAt}")
    void save(@Param("owner")long owner,@Param("id")String id,@Param("s")Settings settings);
    @Insert("INSERT INTO experience_award_verification_items(experience_id,revision_no,award_id,request_id) VALUES(#{id},#{version},#{i.awardId},#{i.requestId})") void item(@Param("id")String id,@Param("version")long version,@Param("i")Item item);
    @Insert("INSERT INTO experience_award_verification_commands(experience_id,request_key,request_hash,result_version,revision_no,selected_count,consent_accepted,policy_version,recorded_at) VALUES(#{id},#{key},#{hash},#{s.version},#{s.contentVersion},#{s.selectedCount},#{consent},'AWARD_VERIFICATION_V1',#{s.recordedAt})")
    void remember(@Param("id")String id,@Param("key")String key,@Param("hash")String hash,@Param("s")Settings settings,@Param("consent")boolean consent);
    @Insert("INSERT INTO experience_award_verification_command_items(experience_id,request_key,revision_no,award_id,request_id) VALUES(#{id},#{key},#{version},#{i.awardId},#{i.requestId})")
    void rememberItem(@Param("id")String id,@Param("key")String key,@Param("version")long version,@Param("i")Item item);
    String VALID="""
        FROM evidence_review_requests r JOIN evidence_review_decisions d ON d.request_id=r.id
        AND d.decision='APPROVED' AND d.source_type='MATERIAL_REVIEW' AND d.reviewer_id=r.reviewer_id AND d.request_version=r.version
        JOIN experience_revision_awards a ON a.experience_id=r.experience_id AND a.revision_no=r.revision_no AND a.award_id=r.award_id AND a.owner_id=r.owner_id
        WHERE r.owner_id=#{owner} AND r.experience_id=#{id} AND r.revision_no=#{version} AND r.award_id=#{award}
        AND r.status='APPROVED' AND r.reviewer_id<>r.owner_id
        """;
    @Select("SELECT r.id "+VALID) String approved(@Param("owner")long owner,@Param("id")String id,@Param("version")long version,@Param("award")String award);
    @Select("SELECT 'MATERIAL_REVIEW' AS source_type,'本版本该奖项所选材料经平台审核' AS statement "+VALID+" AND r.id=#{request}")
    Summary eligible(@Param("owner")long owner,@Param("id")String id,@Param("version")long version,@Param("award")String award,@Param("request")String request);
    @Select("SELECT 'MATERIAL_REVIEW' AS source_type,'本版本该奖项所选材料经平台审核' AS statement "+VALID+" AND r.id=(SELECT i.request_id FROM experience_award_verification_items i WHERE i.experience_id=#{id} AND i.revision_no=#{version} AND i.award_id=#{award})")
    Summary published(@Param("owner")long owner,@Param("id")String id,@Param("version")long version,@Param("award")String award);
}
