package com.competitionpartner.modules.resume.mapper;

import com.competitionpartner.modules.resume.dto.EvidenceReviewDtos.*;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface EvidenceReviewMapper {
    String FIELDS="id,experience_id,revision_no AS content_version,award_id,status,version AS request_version,policy_version,consented_at,withdrawn_at";
    @Select("SELECT "+FIELDS+" FROM evidence_review_requests WHERE experience_id=#{id} AND revision_no=#{version} AND id=#{request}")
    @Options(useCache=false,flushCache=Options.FlushCachePolicy.TRUE)
    Row read(@Param("id") String id,@Param("version") long version,@Param("request") String request);
    @Select("SELECT "+FIELDS+" FROM evidence_review_requests WHERE experience_id=#{id} AND revision_no=#{version} ORDER BY consented_at DESC,id DESC LIMIT #{size} OFFSET #{offset}")
    List<Row> list(@Param("id") String id,@Param("version") long version,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM evidence_review_requests WHERE experience_id=#{id} AND revision_no=#{version}")
    long count(@Param("id") String id,@Param("version") long version);
    @Select("SELECT COUNT(*) FROM evidence_review_requests WHERE experience_id=#{id} AND revision_no=#{version} AND pending_target=#{target}")
    long pending(@Param("id") String id,@Param("version") long version,@Param("target") String target);
    @Select("SELECT COUNT(*) FROM evidence_review_requests WHERE experience_id=#{id} AND revision_no=#{version} AND reserved_target=#{target} AND status='APPROVED'")
    long approved(@Param("id") String id,@Param("version") long version,@Param("target") String target);
    @Insert("INSERT INTO evidence_review_requests(id,experience_id,revision_no,owner_id,award_id,policy_version,consented_at) VALUES(#{request},#{id},#{version},#{actor},#{award},'EVIDENCE_REVIEW_V1',#{now})")
    void insert(@Param("request") String request,@Param("id") String id,@Param("version") long version,@Param("actor") long actor,@Param("award") String award,@Param("now") Instant now);
    @Insert("INSERT INTO evidence_review_files(request_id,experience_id,revision_no,file_id) SELECT id,experience_id,revision_no,#{file} FROM evidence_review_requests WHERE id=#{request}")
    void selectFile(@Param("request") String request,@Param("file") String file);
    @Select("SELECT f.id AS file_id,f.media_type,f.byte_size,f.created_at FROM evidence_review_files s JOIN experience_evidence f ON f.id=s.file_id WHERE s.request_id=#{request} ORDER BY f.id")
    List<SelectedFile> files(String request);
    @Update("UPDATE evidence_review_requests SET status='WITHDRAWN',version=version+1,withdrawn_at=#{now} WHERE id=#{request} AND status='PENDING' AND version=#{expected}")
    int withdraw(@Param("request") String request,@Param("expected") long expected,@Param("now") Instant now);
    @Select("SELECT request_hash,request_id,result_version AS request_version,result_status AS status,recorded_at FROM evidence_review_commands WHERE experience_id=#{id} AND request_key=#{key}")
    Command receipt(@Param("id") String id,@Param("key") String key);
    @Insert("INSERT INTO evidence_review_commands(experience_id,request_key,request_hash,request_id,actor_id,operation,result_version,result_status,recorded_at) VALUES(#{id},#{key},#{hash},#{receipt.requestId},#{actor},#{operation},#{receipt.requestVersion},#{receipt.status},#{receipt.recordedAt})")
    void remember(@Param("id") String id,@Param("key") String key,@Param("hash") String hash,@Param("actor") long actor,@Param("operation") String operation,@Param("receipt") Receipt receipt);
}
