package com.competitionpartner.modules.governance.mapper;

import com.competitionpartner.modules.governance.dto.ReportDtos.*;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ReportMapper {
    String STATE="CASE WHEN decided_at IS NOT NULL THEN 'DECIDED' WHEN assigned_to IS NULL THEN 'PENDING' ELSE 'CLAIMED' END";
    String COLUMNS="id,kind,reference_code AS reference,CAST(related_team AS CHAR) team_id,reason,created_at";
    record Lock(String id,Long assignedTo,String command,Outcome outcome,String explanation){}
    @Select("SELECT "+COLUMNS+" FROM reports WHERE reporter_id=#{actor} AND command_id=#{key}")
    Detail previous(long actor,String key);
    @Insert("""
        INSERT INTO reports(id,reporter_id,command_id,kind,reference_code,related_team,reason,created_at)
        VALUES(#{id},#{actor},#{key},#{body.kind},#{body.reference},#{team},#{body.reason},#{now})
        """)
    void submit(String id,long actor,String key,Submit body,Long team,Instant now);

    @Select("SELECT "+COLUMNS+","+STATE+" AS state,outcome,explanation,decided_at FROM reports WHERE reporter_id=#{actor} ORDER BY created_at DESC,id LIMIT 20 OFFSET #{offset}")
    List<History> history(long actor,long offset);

    // 不以编号探查对象是否存在。按被举报对象和实时成员历史排除当事人，不给普通审核员返回举报人身份。
    String INDEPENDENT="""
        FROM reports r WHERE r.reporter_id<>#{actor}
          AND NOT (r.kind IN ('USER','REVIEW') AND r.reference_code=CAST(#{actor} AS CHAR))
          AND NOT EXISTS(SELECT 1 FROM competition_scopes s WHERE r.kind='COMPETITION'
              AND s.id=CAST(IF(r.kind='COMPETITION',r.reference_code,'0') AS UNSIGNED) AND s.owner_user_id=#{actor})
          AND NOT EXISTS(SELECT 1 FROM competition_review_tasks t WHERE r.kind='COMPETITION'
              AND t.scope_id=CAST(IF(r.kind='COMPETITION',r.reference_code,'0') AS UNSIGNED) AND t.assignee_user_id=#{actor})
          AND NOT EXISTS(SELECT 1 FROM team_memberships m WHERE m.user_id=#{actor}
              AND m.team_id=IF(r.kind='TEAM',CAST(IF(r.kind='TEAM',r.reference_code,'0') AS UNSIGNED),r.related_team))
          AND NOT EXISTS(SELECT 1 FROM teams t WHERE t.captain_id=#{actor}
              AND t.id=IF(r.kind='TEAM',CAST(IF(r.kind='TEAM',r.reference_code,'0') AS UNSIGNED),r.related_team))
          AND NOT EXISTS(SELECT 1 FROM team_recruitment_submissions s WHERE r.kind='TEAM'
              AND s.team_id=CAST(IF(r.kind='TEAM',r.reference_code,'0') AS UNSIGNED) AND s.closed_by=#{actor})
          AND NOT EXISTS(SELECT 1 FROM review_appeals a
              LEFT JOIN review_appeal_assignments first_case ON a.id=first_case.appeal_id
              LEFT JOIN review_reconsiderations second_case ON a.id=second_case.appeal_id
              WHERE r.kind='REVIEW' AND a.team_id=r.related_team AND #{actor} IN (first_case.reviewer_id,second_case.assigned_to))
          AND NOT EXISTS(SELECT 1 FROM public_resume_profiles p WHERE r.kind='PUBLIC_RESUME' AND p.owner_id=#{actor} AND p.public_id=r.reference_code)
        """;
    @Select("SELECT r.id,kind,created_at,"+STATE+" state "+INDEPENDENT+
        " AND r.decided_at IS NULL AND ((#{mine} AND assigned_to=#{actor}) OR (NOT #{mine} AND assigned_to IS NULL)) ORDER BY created_at,id LIMIT 20 OFFSET #{offset}")
    List<Ticket> queue(long actor,boolean mine,long offset);
    @Select("SELECT r.id,r.assigned_to,r.decision_command AS command,r.outcome,r.explanation "+INDEPENDENT+
        " AND r.id=#{id} FOR UPDATE")
    Lock lock(long actor,String id);
    @Update("UPDATE reports SET assigned_to=#{actor},assigned_at=#{now} WHERE id=#{id} AND assigned_to IS NULL AND decided_at IS NULL")
    int claim(long actor,String id,Instant now);
    @Select("SELECT "+COLUMNS+" FROM reports WHERE assigned_to=#{actor} AND id=#{id} AND decided_at IS NULL")
    Detail detail(long actor,String id);
    @Update("""
        UPDATE reports SET decision_command=#{key},outcome=#{body.outcome},explanation=#{body.explanation},decided_at=#{now}
        WHERE assigned_to=#{actor} AND id=#{id} AND decided_at IS NULL
        """)
    int decide(long actor,String id,String key,Decision body,Instant now);
    @Insert("INSERT INTO report_events(report_id,actor_id,action,recorded_at) VALUES(#{id},#{actor},#{action},#{now})")
    void event(String id,long actor,String action,Instant now);
    @Select("""
        SELECT (SELECT COUNT(*) FROM users WHERE status='ACTIVE') active_users,
          (SELECT COUNT(*) FROM competition_scopes s JOIN competition_revisions c ON c.id=s.approved_revision_id
              WHERE s.publication_status='PUBLISHED' AND c.review_status='APPROVED' AND (#{esports} OR c.category_code<>'ESPORTS')) competitions,
          (SELECT COUNT(*) FROM teams t JOIN competition_revisions c ON c.id=COALESCE(t.working_revision_id,t.creation_revision_id)
              WHERE t.lifecycle='ACTIVE' AND (#{esports} OR c.category_code<>'ESPORTS')) teams,
          (SELECT COUNT(*) FROM public_resume_profiles p JOIN users u ON u.id=p.owner_id WHERE p.enabled=1
              AND u.status='ACTIVE' AND u.age_band='ADULT' AND p.eligibility_version=u.resume_eligibility_version) published_resumes,
          (SELECT COUNT(*) FROM reports WHERE decided_at IS NULL) open_reports,
          (SELECT COUNT(*) FROM account_change_requests WHERE state='PENDING') pending_accounts,
          (SELECT COUNT(*) FROM competition_review_tasks t JOIN competition_revisions c ON c.id=t.revision_id
              WHERE t.state='PENDING' AND (#{esports} OR c.category_code<>'ESPORTS')) pending_competitions,
          (SELECT COUNT(*) FROM review_reconsiderations WHERE authorized=1 AND outcome IS NULL) pending_rechecks
        """)
    Stats stats(boolean esports);
    @Select("SELECT report_id AS id,CAST(actor_id AS CHAR) actor,action,recorded_at FROM report_events WHERE action<>'SUBMIT' ORDER BY report_events.id DESC LIMIT 50")
    List<Event> recent();
}
