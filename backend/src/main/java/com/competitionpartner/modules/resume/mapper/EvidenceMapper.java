package com.competitionpartner.modules.resume.mapper;

import com.competitionpartner.modules.resume.dto.EvidenceDtos.*;
import java.util.List;
import org.apache.ibatis.annotations.*;
@Mapper
public interface EvidenceMapper {
    String COLUMNS="id,experience_id,revision_no AS version,award_id,media_type,byte_size,created_at,sha256,request_hash";
    @Select("SELECT "+COLUMNS+" FROM experience_evidence WHERE experience_id=#{id} AND revision_no=#{version} ORDER BY created_at,id")
    List<Stored> list(@Param("id") String id,@Param("version") long version);
    @Select("SELECT "+COLUMNS+" FROM experience_evidence WHERE experience_id=#{id} AND request_key=#{key}")
    Stored receipt(@Param("id") String id,@Param("key") String key);
    @Select("SELECT "+COLUMNS+" FROM experience_evidence WHERE experience_id=#{id} AND revision_no=#{version} AND id=#{file}")
    Stored find(@Param("id") String id,@Param("version") long version,@Param("file") String file);
    @Insert("INSERT INTO experience_evidence(id,experience_id,revision_no,owner_id,award_id,media_type,byte_size,sha256,request_key,request_hash,created_at) VALUES(#{f.id},#{f.experienceId},#{f.version},#{actor},#{f.awardId},#{f.mediaType},#{f.byteSize},#{f.sha256},#{key},#{f.requestHash},#{f.createdAt})")
    void insert(@Param("actor") long actor,@Param("key") String key,@Param("f") Stored file);
}
