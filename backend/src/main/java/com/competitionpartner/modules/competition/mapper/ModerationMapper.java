package com.competitionpartner.modules.competition.mapper;

import com.competitionpartner.modules.competition.domain.*;
import com.competitionpartner.modules.competition.dto.ModerationDtos.ReviewEvent;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ModerationMapper {
    @Select("SELECT id AS revision_id,ends_at FROM competition_revisions WHERE id=#{revision} AND scope_id=#{scope} AND review_status='APPROVED'")
    com.competitionpartner.modules.competition.service.TeamCompetitionAccess.ReviewSource reviewSource(@Param("scope") long scope,@Param("revision") long revision);
    String BASE="""
        FROM competition_revisions r JOIN competition_scopes c ON c.id=r.scope_id
        JOIN competition_events e ON e.id=c.event_id JOIN competition_series s ON s.id=e.series_id
        LEFT JOIN competition_links a ON a.revision_id=r.id AND a.link_type='ANNOUNCEMENT'
        LEFT JOIN competition_links b ON b.revision_id=r.id AND b.link_type='REGISTRATION'
        """;
    String PUBLIC="c.publication_status='PUBLISHED' AND c.approved_revision_id=r.id AND r.review_status='APPROVED'";
    // 列表与招募共用赛事侧条件。需由调用方另行限定已审公开版本和开放领域。
    String TEAM_CREATION_FILTER="""
          AND r.entry_mode='TEAM' AND r.min_members IS NOT NULL AND r.max_members IS NOT NULL
          AND r.registration_closes_at > #{now} AND r.registration_suspension!='SUSPENDED'
          AND r.event_progress NOT IN ('ENDED','CANCELLED')
        """;
    String PUBLIC_RECRUITMENT_SOURCES="""
        SELECT c.id AS scope_id,r.id AS revision_id,r.min_members,r.max_members,r.registration_closes_at,r.category_code,
               r.title,c.scope_name
        FROM competition_scopes c JOIN competition_revisions r ON r.scope_id=c.id AND r.id=c.approved_revision_id
        WHERE
        """+PUBLIC+TEAM_CREATION_FILTER;
    String QUEUE="""
        FROM competition_review_tasks t JOIN competition_revisions r ON r.id=t.revision_id
        JOIN competition_scopes c ON c.id=t.scope_id
        WHERE t.state='PENDING' AND r.review_status='PENDING' AND c.current_revision_id=r.id
          AND c.owner_user_id<>#{actor} AND (t.assignee_user_id IS NULL OR t.assignee_user_id=#{actor})
        """;
    @Select("SELECT id,owner_user_id,current_revision_id,approved_revision_id,publication_status,publication_version FROM competition_scopes WHERE id=#{id} FOR UPDATE")
    CompetitionDraftRow lockScope(long id);
    // Only a previously approved public identity may receive a public unavailability summary.
    @Select("SELECT c.publication_status FROM competition_scopes c JOIN competition_revisions r ON r.id=c.approved_revision_id AND r.scope_id=c.id AND r.review_status='APPROVED' WHERE c.id=#{id} AND c.publication_status IN ('SUSPENDED','ARCHIVED')")
    String publicUnavailableStatus(long id);
    @Select("SELECT scope_id FROM competition_revisions WHERE id=#{revision}") Long scopeForRevision(long revision);
    @Select(CompetitionDraftMapper.FIELDS+BASE+"WHERE r.id=#{revision}") CompetitionDraftRow revision(long revision);
    @Select("SELECT revision_id,scope_id,assignee_user_id,state FROM competition_review_tasks WHERE revision_id=#{revision}")
    ReviewTaskRow task(long revision);
    @Select("""
        SELECT r.id AS revision_id,c.id,r.revision_no,r.version,r.title,r.category_code,r.submitted_at,t.assignee_user_id
        """+QUEUE+"ORDER BY r.submitted_at,r.id LIMIT #{size} OFFSET #{offset}")
    List<CompetitionDraftRow> queue(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) "+QUEUE) long queueCount(long actor);
    @Insert("INSERT INTO competition_review_tasks(revision_id,scope_id) VALUES(#{revision},#{scope})")
    void createTask(@Param("revision") long revision,@Param("scope") long scope);
    @Update("UPDATE competition_review_tasks SET assignee_user_id=#{actor},claimed_at=#{now} WHERE revision_id=#{revision} AND state='PENDING' AND assignee_user_id IS NULL")
    int claim(@Param("revision") long revision,@Param("actor") long actor,@Param("now") Instant now);
    @Update("UPDATE competition_review_tasks SET state=#{state},finished_at=#{now} WHERE revision_id=#{revision} AND state='PENDING'")
    int finishTask(@Param("revision") long revision,@Param("state") String state,@Param("now") Instant now);
    @Update("""
        UPDATE competition_revisions SET review_status='PENDING',version=version+1,submitted_at=#{now},updated_at=CURRENT_TIMESTAMP(6)
        WHERE id=#{revision} AND review_status='DRAFT' AND version=#{version}
        """)
    int submit(@Param("revision") long revision,@Param("version") long version,@Param("now") Instant now);
    @Update("""
        UPDATE competition_revisions SET review_status=#{status},version=version+1,review_note=#{note},
          source_verified_at=#{verifiedAt},updated_at=CURRENT_TIMESTAMP(6)
        WHERE id=#{revision} AND review_status='PENDING' AND version=#{version}
        """)
    int decide(@Param("revision") long revision,@Param("version") long version,@Param("status") String status,
                @Param("note") String note,@Param("verifiedAt") Instant verifiedAt);
    @Update("UPDATE competition_scopes SET publication_status='SUSPENDED' WHERE id=#{scope} AND approved_revision_id IS NOT NULL AND publication_status<>'ARCHIVED'")
    void suspend(long scope);
    @Update("UPDATE competition_scopes SET approved_revision_id=#{revision},publication_status='PUBLISHED' WHERE id=#{scope} AND publication_status<>'ARCHIVED'")
    void publish(@Param("scope") long scope,@Param("revision") long revision);
    @Insert("""
        INSERT INTO competition_revisions(scope_id,revision_no,submitted_by,version,title,category_code,summary,eligibility_text,
          entry_mode,min_members,max_members,location_mode,location_text,registration_opens_at,registration_closes_at,
          starts_at,ends_at,time_zone,source_observed_at,registration_suspension,event_progress)
        SELECT scope_id,revision_no+1,submitted_by,version+1,title,category_code,summary,eligibility_text,
          entry_mode,min_members,max_members,location_mode,location_text,registration_opens_at,registration_closes_at,
          starts_at,ends_at,time_zone,source_observed_at,registration_suspension,event_progress FROM competition_revisions WHERE id=#{previous}
        """)
    @Options(useGeneratedKeys=true,keyProperty="key.id") void cloneRevision(@Param("key") InsertedId key,@Param("previous") long previous);
    @Insert("INSERT INTO competition_links(revision_id,link_type,url,target_host) SELECT #{revision},link_type,url,target_host FROM competition_links WHERE revision_id=#{previous}")
    void cloneLinks(@Param("previous") long previous,@Param("revision") long revision);
    @Insert("INSERT INTO review_events(scope_id,revision_id,actor_user_id,action,note,checks_json) VALUES(#{scope},#{revision},#{actor},#{action},#{note},#{checks})")
    void event(@Param("scope") long scope,@Param("revision") long revision,@Param("actor") long actor,
                @Param("action") String action,@Param("note") String note,@Param("checks") String checks);
    @Select("SELECT action,note,created_at FROM review_events WHERE revision_id=#{revision} ORDER BY id")
    @ConstructorArgs({@Arg(column="action",javaType=String.class),@Arg(column="note",javaType=String.class),@Arg(column="created_at",javaType=Instant.class)})
    List<ReviewEvent> events(long revision);
    @Select("SELECT request_hash,response_json FROM business_idempotency WHERE actor_user_id=#{actor} AND operation=#{operation} AND target_id=#{target} AND idempotency_key=#{key}")
    IdempotencyRow idempotency(@Param("actor") long actor,@Param("operation") String operation,@Param("target") long target,@Param("key") String key);
    @Insert("INSERT INTO business_idempotency(actor_user_id,operation,target_id,idempotency_key,request_hash,response_json) VALUES(#{actor},#{operation},#{target},#{key},#{hash},#{response})")
    void remember(@Param("actor") long actor,@Param("operation") String operation,@Param("target") long target,@Param("key") String key,@Param("hash") String hash,@Param("response") String response);
    @Insert("INSERT INTO published_competition_keys(identity_hash,scope_id) VALUES(#{hash},#{scope}) ON DUPLICATE KEY UPDATE identity_hash=identity_hash")
    void reserveIdentity(@Param("hash") String hash,@Param("scope") long scope);
    @Select("SELECT scope_id FROM published_competition_keys WHERE identity_hash=#{hash} FOR UPDATE") Long identityOwner(String hash);
    @Select(CompetitionDraftMapper.FIELDS+BASE+"WHERE "+PUBLIC+" ORDER BY r.source_verified_at DESC,c.id DESC LIMIT #{size} OFFSET #{offset}")
    List<CompetitionDraftRow> published(@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) "+BASE+"WHERE "+PUBLIC) long publishedCount();
    @Select(CompetitionDraftMapper.FIELDS+BASE+"WHERE "+PUBLIC+" AND c.id=#{scope}") CompetitionDraftRow publishedDetail(long scope);
}
