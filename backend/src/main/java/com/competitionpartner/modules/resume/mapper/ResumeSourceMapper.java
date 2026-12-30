package com.competitionpartner.modules.resume.mapper;

import com.competitionpartner.modules.resume.dto.ResumeSourceDtos.Summary;
import java.time.Instant;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ResumeSourceMapper {
    record Stored(long version,long contentVersion,boolean enabled,Instant recordedAt) {}
    record Command(String requestHash,long version,long contentVersion,boolean enabled,Instant recordedAt) {}
    @Select("SELECT version,revision_no AS content_version,enabled,recorded_at FROM experience_source_settings WHERE experience_id=#{id}")
    Stored read(String id);
    @Insert("INSERT INTO experience_source_settings(experience_id,owner_id,version,revision_no,enabled,policy_version,recorded_at) VALUES(#{id},#{owner},#{s.version},#{s.contentVersion},#{s.enabled},'RESUME_SOURCE_V1',#{s.recordedAt}) ON DUPLICATE KEY UPDATE version=#{s.version},revision_no=#{s.contentVersion},enabled=#{s.enabled},recorded_at=#{s.recordedAt}")
    void save(@Param("owner") long owner,@Param("id") String id,@Param("s") Stored settings);
    @Select("SELECT request_hash,result_version AS version,revision_no AS content_version,enabled,recorded_at FROM experience_source_commands WHERE experience_id=#{id} AND request_key=#{key}")
    Command command(@Param("id") String id,@Param("key") String key);
    @Insert("INSERT INTO experience_source_commands(experience_id,request_key,request_hash,result_version,revision_no,enabled,consent_accepted,policy_version,recorded_at) VALUES(#{id},#{key},#{hash},#{s.version},#{s.contentVersion},#{s.enabled},#{consent},'RESUME_SOURCE_V1',#{s.recordedAt})")
    void remember(@Param("id") String id,@Param("key") String key,@Param("hash") String hash,@Param("s") Stored settings,@Param("consent") boolean consent);

    // The linked snapshot must still be the exact currently approved public source.
    // Never follow a newer approved revision or return any team/member identifiers.
    @Select("""
        SELECT 'SITE_MEMBERSHIP' AS source_type,l.competition_title
        FROM experience_revision_team_links l
        JOIN competition_scopes c ON c.id=l.scope_id AND c.approved_revision_id=l.competition_revision_id AND c.publication_status='PUBLISHED'
        JOIN competition_revisions r ON r.id=l.competition_revision_id AND r.scope_id=l.scope_id AND r.review_status='APPROVED'
        WHERE l.experience_id=#{id} AND l.revision_no=#{version} AND l.owner_id=#{owner}
          AND BINARY l.competition_title=BINARY r.title AND l.category_code=r.category_code
        UNION ALL
        SELECT 'USER_CLAIM' AS source_type,l.competition_title
        FROM experience_revision_event_links l
        JOIN competition_scopes c ON c.id=l.scope_id AND c.approved_revision_id=l.competition_revision_id AND c.publication_status='PUBLISHED'
        JOIN competition_revisions r ON r.id=l.competition_revision_id AND r.scope_id=l.scope_id AND r.review_status='APPROVED'
        WHERE l.experience_id=#{id} AND l.revision_no=#{version} AND l.owner_id=#{owner}
          AND BINARY l.competition_title=BINARY r.title AND l.category_code=r.category_code
        """)
    Summary eligible(@Param("owner") long owner,@Param("id") String id,@Param("version") long version);
}
