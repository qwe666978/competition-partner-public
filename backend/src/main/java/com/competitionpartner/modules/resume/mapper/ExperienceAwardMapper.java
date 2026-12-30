package com.competitionpartner.modules.resume.mapper;

import com.competitionpartner.modules.resume.dto.ExperienceAwardDtos.*;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ExperienceAwardMapper {
    @Select("SELECT award_id,name,level_text,awarded_on,source_type,created_at FROM experience_revision_awards WHERE experience_id=#{id} AND revision_no=#{version} ORDER BY created_at,award_id")
    List<Award> read(@Param("id") String id,@Param("version") long version);
    @Insert("INSERT INTO experience_revision_awards(experience_id,revision_no,award_id,owner_id,name,level_text,awarded_on,created_at) VALUES(#{id},#{version},#{awardId},#{actor},#{c.name},#{c.levelText},#{c.awardedOn},#{now})")
    void insert(@Param("actor") long actor,@Param("id") String id,@Param("version") long version,@Param("awardId") String awardId,@Param("c") Add content,@Param("now") Instant now);
    @Insert("INSERT INTO experience_revision_awards(experience_id,revision_no,award_id,owner_id,name,level_text,awarded_on,source_type,created_at) SELECT experience_id,#{next},award_id,owner_id,name,level_text,awarded_on,source_type,created_at FROM experience_revision_awards WHERE experience_id=#{id} AND revision_no=#{previous}")
    void copy(@Param("id") String id,@Param("previous") long previous,@Param("next") long next);
    @Insert("INSERT INTO experience_revision_awards(experience_id,revision_no,award_id,owner_id,name,level_text,awarded_on,source_type,created_at) SELECT experience_id,#{next},award_id,owner_id,name,level_text,awarded_on,source_type,created_at FROM experience_revision_awards WHERE experience_id=#{id} AND revision_no=#{previous} AND award_id<>#{awardId}")
    void copyExcept(@Param("id") String id,@Param("previous") long previous,@Param("next") long next,@Param("awardId") String awardId);
}
