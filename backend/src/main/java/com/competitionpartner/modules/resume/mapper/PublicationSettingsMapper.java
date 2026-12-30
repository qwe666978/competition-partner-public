package com.competitionpartner.modules.resume.mapper;
import java.time.Instant;
import org.apache.ibatis.annotations.*;
@Mapper
public interface PublicationSettingsMapper {
 record Stored(long version,long contentVersion,boolean enabled,int fieldMask){}
 record Command(String requestHash,long version,long contentVersion,boolean enabled,Instant recordedAt){}
 @Select("SELECT version,revision_no AS content_version,enabled,field_mask FROM experience_publication_settings WHERE experience_id=#{id}")
 Stored read(String id);
 @Select("SELECT age_band FROM users WHERE id=#{actor}") String age(long actor);
 @Insert("INSERT INTO experience_publication_settings(experience_id,owner_id,version,revision_no,enabled,field_mask,policy_version,recorded_at) VALUES(#{id},#{actor},#{s.version},#{s.contentVersion},#{s.enabled},#{s.fieldMask},'RESUME_PUBLICATION_V1',#{now}) ON DUPLICATE KEY UPDATE version=#{s.version},revision_no=#{s.contentVersion},enabled=#{s.enabled},field_mask=#{s.fieldMask},recorded_at=#{now}")
 void save(@Param("id") String id,@Param("actor") long actor,@Param("s") Stored value,@Param("now") Instant now);
 @Select("SELECT request_hash,result_version AS version,revision_no AS content_version,enabled,recorded_at FROM experience_publication_commands WHERE experience_id=#{id} AND request_key=#{key}")
 Command receipt(@Param("id") String id,@Param("key") String key);
 @Insert("INSERT INTO experience_publication_commands(experience_id,request_key,request_hash,result_version,revision_no,enabled,recorded_at) VALUES(#{id},#{key},#{hash},#{s.version},#{s.contentVersion},#{s.enabled},#{now})")
 void remember(@Param("id") String id,@Param("key") String key,@Param("hash") String hash,@Param("s") Stored value,@Param("now") Instant now);
}
