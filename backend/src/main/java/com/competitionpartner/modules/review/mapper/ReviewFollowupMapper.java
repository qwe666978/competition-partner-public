package com.competitionpartner.modules.review.mapper;

import com.competitionpartner.modules.review.dto.ReviewFollowupDtos.*;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ReviewFollowupMapper {
    record Recheck(boolean authorized,long version,Instant requestedAt,Long assignedTo,String outcome,String explanation,Instant decidedAt){}
    record Prior(String appealId,byte[] digest){}
    @Select("""
        SELECT CAST(id AS CHAR) id,private_note,authorized,version,created_at FROM review_appeal_supplements
        WHERE appeal_id=#{id} ORDER BY id
        """)
    List<Note> notes(String id);
    @Select("""
        SELECT private_note AS text,created_at FROM review_appeal_supplements
        WHERE appeal_id=#{id} AND authorized=1 ORDER BY id
        """)
    List<SharedNote> authorizedNotes(String id);

    @Insert("INSERT INTO review_appeal_supplements(appeal_id,private_note,authorized,version,created_at) VALUES(#{id},#{text},TRUE,1,#{now})")
    void add(String id,String text,Instant now);
    @Select("SELECT LAST_INSERT_ID()") Long insertedNote();
    @Update("""
        UPDATE review_appeal_supplements SET authorized=#{authorized},version=version+1
        WHERE appeal_id=#{id} AND id=#{note} AND version=#{version}
        """)
    int changeNote(String id,long note,long version,boolean authorized);
    @Select("""
        SELECT authorized,version,requested_at,assigned_to,outcome,explanation,decided_at
        FROM review_reconsiderations WHERE appeal_id=#{id}
        """)
    Recheck recheck(String id);
    @Select("SELECT statement_text FROM review_reconsiderations WHERE appeal_id=#{id}") String statement(String id);
    @Insert("INSERT INTO review_reconsiderations(appeal_id,statement_text,authorized,version,requested_at) VALUES(#{id},#{text},TRUE,1,#{now})")
    void request(String id,String text,Instant now);
    @Update("""
        UPDATE review_reconsiderations SET authorized=#{authorized},version=version+1
        WHERE appeal_id=#{id} AND version=#{version} AND outcome IS NULL
        """)
    int change(String id,long version,boolean authorized);

    // 领取、详情和结论使用相同的独立性约束。
    String AVAILABLE="""
        FROM review_reconsiderations x
        JOIN review_appeals a ON a.id=x.appeal_id
        JOIN review_appeal_decisions d ON d.appeal_id=a.id
        JOIN users u ON u.id=a.reviewee_id AND u.status='ACTIVE'
        WHERE a.reviewee_id<>#{actor} AND a.reviewer_id<>#{actor} AND d.actor_id<>#{actor}
          AND x.authorized=1 AND x.outcome IS NULL
          AND (x.assigned_to IS NULL OR x.assigned_to=#{actor})
          AND NOT EXISTS(SELECT 1 FROM team_memberships m WHERE m.team_id=a.team_id AND m.user_id=#{actor})
        """;
    @Select("SELECT x.appeal_id id,x.requested_at,x.assigned_to IS NOT NULL claimed "+AVAILABLE+
        " ORDER BY claimed DESC,x.requested_at,x.appeal_id LIMIT 50 OFFSET #{offset}")
    List<WorkItem> queue(long actor,long offset);
    @Select("SELECT COUNT(*) "+AVAILABLE+" AND x.appeal_id=#{id}") int allowed(long actor,String id);
    @Update("""
        UPDATE review_reconsiderations SET assigned_to=#{actor},assigned_at=#{now},version=version+1
        WHERE appeal_id=#{id} AND assigned_to IS NULL AND authorized=1 AND outcome IS NULL
        """)
    int claim(String id,long actor,Instant now);
    @Update("""
        UPDATE review_reconsiderations SET outcome=#{body.outcome},explanation=#{body.explanation},decided_at=#{now},version=version+1
        WHERE appeal_id=#{id} AND assigned_to=#{actor} AND authorized=1 AND version=#{body.expectedVersion} AND outcome IS NULL
        """)
    int decide(String id,long actor,Decision body,Instant now);
    @Select("SELECT appeal_id,body_digest FROM review_followup_audit WHERE actor_id=#{actor} AND command_key=#{key}")
    Prior previous(long actor,String key);
    @Insert("""
        INSERT INTO review_followup_audit(appeal_id,actor_id,action,note_id,recorded_at,command_key,body_digest)
        VALUES(#{id},#{actor},#{action},#{note},#{now},#{key},#{digest})
        """)
    void audit(String id,long actor,String action,Long note,Instant now,String key,byte[] digest);
}
