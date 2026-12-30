package com.competitionpartner.modules.competition.mapper;

import com.competitionpartner.modules.competition.domain.*;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ArchiveAppealMapper {
    String REVIEW="FROM competition_archive_appeals a JOIN competition_publication_events e ON e.scope_id=a.scope_id AND e.version=a.archive_version AND e.action='ARCHIVED' JOIN competition_scopes s ON s.id=a.scope_id WHERE a.applicant_id<>#{actor} AND e.actor_id<>#{actor} ";
    String REVIEW_FIELDS="SELECT a.id,a.scope_id,a.applicant_id,a.archive_version,a.reason,a.state,a.created_at,a.decision_reason,a.decided_at,e.reason AS archive_reason,s.publication_status,s.publication_version ";
    @Select(REVIEW_FIELDS+REVIEW+"AND a.state='PENDING' ORDER BY a.id LIMIT #{size} OFFSET #{offset}")
    List<ArchiveAppealRow> reviewQueue(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) "+REVIEW+"AND a.state='PENDING'") long reviewCount(long actor);
    @Select(REVIEW_FIELDS+REVIEW+"AND a.id=#{id}") ArchiveAppealRow review(@Param("actor") long actor,@Param("id") long id);
    @Select(REVIEW_FIELDS+REVIEW+"AND a.id=#{id} FOR UPDATE") ArchiveAppealRow lockReview(@Param("actor") long actor,@Param("id") long id);
    @Select("SELECT scope_id FROM competition_archive_appeals WHERE id=#{id}") Long appealScope(long id);
    @Update("UPDATE competition_archive_appeals SET state=#{state},decision_reason=#{reason},decided_by=#{actor},decided_at=#{now} WHERE id=#{id} AND state='PENDING'")
    int decide(@Param("id") long id,@Param("state") String state,@Param("reason") String reason,@Param("actor") long actor,@Param("now") java.time.Instant now);
    @Select("SELECT id,publication_version,publication_status FROM competition_scopes WHERE id=#{id} AND owner_user_id=#{actor}")
    CompetitionDraftRow ownState(@Param("actor") long actor,@Param("id") long id);
    @Select("SELECT revision_id FROM competition_publication_events WHERE scope_id=#{id} AND version=#{version} AND action='ARCHIVED'")
    Long archivedRevision(@Param("id") long id,@Param("version") long version);
    @Select("SELECT COUNT(*) FROM competition_archive_appeals WHERE scope_id=#{id} AND archive_version=#{version} AND state='PENDING'")
    long pending(@Param("id") long id,@Param("version") long version);
    @Select("SELECT reason FROM competition_archive_appeals WHERE scope_id=#{id} AND archive_version=#{version} ORDER BY id DESC LIMIT 1")
    String latestReason(@Param("id") long id,@Param("version") long version);
    @Select("SELECT id,archive_version,reason,state,created_at,decision_reason,decided_at FROM competition_archive_appeals WHERE applicant_id=#{actor} AND scope_id=#{id} ORDER BY id DESC LIMIT #{size} OFFSET #{offset}")
    List<ArchiveAppealRow> list(@Param("actor") long actor,@Param("id") long id,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM competition_archive_appeals WHERE applicant_id=#{actor} AND scope_id=#{id}")
    long count(@Param("actor") long actor,@Param("id") long id);
    @Insert("INSERT INTO competition_archive_appeals(scope_id,archive_version,applicant_id,reason) VALUES(#{id},#{version},#{actor},#{reason})")
    @Options(useGeneratedKeys=true,keyProperty="key.id")
    void insert(@Param("key") InsertedId key,@Param("actor") long actor,@Param("id") long id,@Param("version") long version,@Param("reason") String reason);
}
