package com.competitionpartner.modules.notification.mapper;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ReminderMapper {
    record SettingsRow(boolean deadline,boolean matching,boolean review,long version,Instant lastCheckedAt){}
    record Source(long scopeId,long revisionId){}
    record Window(long scopeId,long revisionId,long teamId,long target){}
    String FIELDS="""
        SELECT deadline_enabled AS deadline,matching_enabled AS matching,review_enabled AS review,
               version,last_checked_at FROM user_reminder_settings WHERE user_id=#{actor}
        """;
    @Select(FIELDS)
    SettingsRow current(long actor);
    @Select(FIELDS+" FOR UPDATE")
    SettingsRow lock(long actor);

    @Insert("""
        INSERT INTO user_reminder_settings(user_id,deadline_enabled,matching_enabled,review_enabled,version,changed_at)
        VALUES(#{actor},#{deadline},#{matching},#{review},1,#{now})
        ON DUPLICATE KEY UPDATE deadline_enabled=#{deadline},matching_enabled=#{matching},review_enabled=#{review},
            version=version+1,changed_at=#{now},last_checked_at=NULL
        """)
    void save(long actor,boolean deadline,boolean matching,boolean review,Instant now);
    @Update("UPDATE user_reminder_settings SET last_checked_at=#{now} WHERE user_id=#{actor} AND version=#{version}")
    int checked(long actor,long version,Instant now);

    @Select("""
        SELECT s.id AS scope_id,r.id AS revision_id
        FROM competition_favorites f JOIN competition_scopes s ON s.id=f.scope_id
          JOIN competition_revisions r ON r.id=s.approved_revision_id AND r.scope_id=s.id
        WHERE f.user_id=#{actor} AND s.publication_status='PUBLISHED' AND r.review_status='APPROVED'
          AND r.registration_closes_at>#{now} AND r.registration_closes_at<=#{until}
          AND r.registration_suspension<>'SUSPENDED' AND r.event_progress NOT IN ('ENDED','CANCELLED')
          AND (#{esports} OR r.category_code<>'ESPORTS')
          AND NOT EXISTS(SELECT 1 FROM notifications n WHERE n.recipient_id=#{actor}
            AND n.event_key=CONCAT('reminder:deadline:',r.id))
        ORDER BY r.registration_closes_at,s.id LIMIT 50
        """)
    List<Source> deadlines(long actor,Instant now,Instant until,boolean esports);

    @Select("""
        SELECT w.scope_id,w.source_revision_id AS revision_id,w.team_id,u.id AS target
        FROM review_cooperation_windows w
          JOIN users u ON u.id=IF(w.user_low_id=#{actor},w.user_high_id,w.user_low_id)
          JOIN competition_revisions c ON c.id=w.source_revision_id
        WHERE #{actor} IN (w.user_low_id,w.user_high_id) AND u.status='ACTIVE'
          AND w.opens_at<=#{now} AND w.closes_at>#{now} AND (#{esports} OR c.category_code<>'ESPORTS')
          AND NOT EXISTS(SELECT 1 FROM collaboration_reviews r WHERE r.team_id=w.team_id
              AND r.reviewer_id=#{actor} AND r.reviewee_id=u.id)
          AND NOT EXISTS(SELECT 1 FROM notifications n WHERE n.recipient_id=#{actor}
              AND n.event_key=CONCAT('reminder:review:',w.team_id,':',u.id))
        ORDER BY w.closes_at,w.team_id,u.id LIMIT 50
        """)
    List<Window> windows(long actor,Instant now,boolean esports);

    @Select("""
        SELECT t.scope_id,r.competition_revision_id AS revision_id
        FROM teams t JOIN team_recruitment_submissions r ON r.id=t.approved_submission_id AND r.team_id=t.id
        WHERE t.id=#{team} AND r.submitted_version=#{version}
          AND NOT EXISTS(SELECT 1 FROM notifications n WHERE n.recipient_id=#{actor}
              AND n.event_key=CONCAT('reminder:match:',t.id,':',r.submitted_version))
        """)
    Source recruitment(long actor,long team,long version);
}
