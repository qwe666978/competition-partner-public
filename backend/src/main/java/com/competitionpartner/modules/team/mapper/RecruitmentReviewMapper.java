package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.team.domain.RecruitmentSubmissionRow;
import com.competitionpartner.modules.team.domain.TeamRow;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface RecruitmentReviewMapper {
    @Select("SELECT (SELECT COUNT(*) FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id WHERE a.team_id=#{team} AND (m.left_at IS NOT NULL OR NOT EXISTS(SELECT 1 FROM team_submission_positions p WHERE p.submission_id=#{submission} AND p.position_id=m.position_id))) + (SELECT COUNT(*) FROM team_submission_positions p WHERE p.submission_id=#{submission} AND p.target_count<(SELECT COUNT(*) FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id WHERE a.team_id=#{team} AND m.position_id=p.position_id))")
    int snapshotMemberProblems(@Param("team") long team,@Param("submission") long submission);
    @Update("UPDATE team_recruitment_submissions SET state='APPROVED',review_version=review_version+1,closed_by=#{actor},closed_at=#{now},close_reason=#{reason} WHERE id=#{id} AND state='PENDING' AND claimed_by=#{actor} AND review_version=#{version}")
    int approve(@Param("id") long id,@Param("actor") long actor,@Param("version") long version,@Param("reason") String reason,@Param("now") Instant now);
    @Update("UPDATE teams SET approved_submission_id=#{submission},version=version+1 WHERE id=#{team} AND version=#{version} AND lifecycle='ACTIVE' AND approved_submission_id IS NULL")
    int approvePointer(@Param("team") long team,@Param("submission") long submission,@Param("version") long version);
    @Insert("INSERT INTO team_recruitment_review_events(submission_id,actor_id,action,review_version,reason,checks_json,created_at) VALUES(#{id},#{actor},'APPROVED',#{version},#{reason},#{checks},#{now})")
    void approvalEvent(@Param("id") long id,@Param("actor") long actor,@Param("version") long version,@Param("reason") String reason,@Param("checks") String checks,@Param("now") Instant now);
    @Select("<script>SELECT COUNT(*) FROM skills WHERE enabled=TRUE AND id IN <foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach></script>")
    int enabledSkills(@Param("ids") java.util.Set<Long> ids);
    @Select("SELECT COUNT(*) FROM active_memberships WHERE team_id=#{team}")
    int activeCount(long team);
    @Select("SELECT COUNT(*) FROM active_memberships a JOIN team_memberships m ON m.id=a.membership_id WHERE a.team_id=#{team} AND a.user_id=#{captain} AND m.left_at IS NULL")
    int activeCaptain(@Param("team") long team,@Param("captain") long captain);
    String QUEUE = """
        FROM team_recruitment_submissions r JOIN teams t ON t.id=r.team_id
        WHERE r.state='PENDING' AND t.lifecycle='ACTIVE'
          AND r.submitted_by<>#{actor} AND t.captain_id<>#{actor}
          AND (r.claimed_by IS NULL OR r.claimed_by=#{actor})
          AND NOT EXISTS(SELECT 1 FROM team_memberships m WHERE m.team_id=r.team_id AND m.user_id=#{actor})
        """;

    @Select("SELECT r.id,r.team_id,r.scope_id,r.name,r.submitted_version,r.review_version,r.claimed_by,r.created_at "
        + QUEUE + " ORDER BY r.created_at,r.id LIMIT #{size} OFFSET #{offset}")
    List<RecruitmentSubmissionRow> queue(@Param("actor") long actor, @Param("size") int size, @Param("offset") long offset);

    @Select("SELECT COUNT(*) " + QUEUE)
    long count(long actor);

    @Select("SELECT * FROM team_recruitment_submissions WHERE id=#{id}")
    RecruitmentSubmissionRow read(long id);

    @Select("SELECT id,scope_id,captain_id,lifecycle,version FROM teams WHERE id=#{id} FOR UPDATE")
    TeamRow lockTeam(long id);

    @Select("SELECT id,scope_id,captain_id,lifecycle,version FROM teams WHERE id=#{id}")
    TeamRow team(long id);

    @Select("SELECT COUNT(*) FROM team_memberships WHERE team_id=#{team} AND user_id=#{actor}")
    int membership(@Param("team") long team, @Param("actor") long actor);

    @Update("""
        UPDATE team_recruitment_submissions
        SET claimed_by=#{actor},claimed_at=#{now},review_version=review_version+1
        WHERE id=#{id} AND state='PENDING' AND claimed_by IS NULL AND review_version=#{version}
        """)
    int claim(@Param("id") long id, @Param("actor") long actor, @Param("version") long version, @Param("now") Instant now);

    @Insert("""
        INSERT INTO team_recruitment_review_events(submission_id,actor_id,action,review_version,created_at)
        VALUES(#{id},#{actor},'CLAIMED',#{version},#{now})
        """)
    void event(@Param("id") long id, @Param("actor") long actor, @Param("version") long version, @Param("now") Instant now);

    @Update("""
        UPDATE team_recruitment_submissions SET state='REJECTED',review_version=review_version+1,
          closed_by=#{actor},closed_at=#{now},close_reason=#{reason}
        WHERE id=#{id} AND state='PENDING' AND claimed_by=#{actor} AND review_version=#{version}
        """)
    int reject(@Param("id") long id, @Param("actor") long actor, @Param("version") long version,
               @Param("reason") String reason, @Param("now") Instant now);

    @Insert("""
        INSERT INTO team_recruitment_review_events(submission_id,actor_id,action,review_version,reason,created_at)
        VALUES(#{id},#{actor},'REJECTED',#{version},#{reason},#{now})
        """)
    void rejectionEvent(@Param("id") long id, @Param("actor") long actor, @Param("version") long version,
                        @Param("reason") String reason, @Param("now") Instant now);
}
