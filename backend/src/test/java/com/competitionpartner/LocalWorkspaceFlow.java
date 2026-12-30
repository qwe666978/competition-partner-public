package com.competitionpartner;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** 仅在 -LocalBrowser 下运行。真实用户、原审核员、独立管理员分别使用隔离的浏览器会话。 */
@GovernanceIntegration
class LocalWorkspaceFlow extends ReviewAppealAccessTestSupport {
    @Test void privateActionsIndependentReviewAndAccountRecovery() throws Exception {
        var appeal = submitted();
        var reporter = appeal.f().b();
        var original = reviewer("MODERATOR");
        var next = reviewer("ADMIN");
        var recover = account();
        authorize(appeal);
        data(original.send("POST", task(appeal) + "/claim", claimBody(), key(), true), 200);

        LocalBrowserCheck.run(db, port, "workspace", Map.of(
            "appeal", appeal.id(), "owner", reporter.email, "target", appeal.f().a().user,
            "moderator", original.email, "admin", next.email, "password", password,
            "recover", recover.email, "recoverId", recover.user));

        assertEquals(4, db.queryForObject("SELECT COUNT(DISTINCT e.action) FROM report_events e JOIN reports r "
            + "ON r.id=e.report_id WHERE r.reporter_id=?", Integer.class, reporter.user));
        assertEquals("ACTIVE", db.queryForObject("SELECT status FROM users WHERE id=?", String.class, recover.user));
        assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM account_status_actions WHERE user_id=?",
            Integer.class, recover.user));
        assertEquals(401, recover.send("GET", "/me/recovery", null, null, false).statusCode());
        // 复核解除展示限制后，原作者授权仍有效。
        data(reporter.send("GET", root(appeal).replace("/appeal", ""), null, null, false), 200);
    }

    @AfterEach void cleanupLocalWorkspace() {
        for (long actor : users) {
            db.update("DELETE e FROM report_events e JOIN reports r ON r.id=e.report_id WHERE r.reporter_id=?", actor);
            db.update("DELETE FROM reports WHERE reporter_id=?", actor);
            db.update("DELETE FROM notifications WHERE recipient_id=? AND (kind='REVIEW_RECHECK_DECIDED' "
                + "OR event_key LIKE 'reminder:%')", actor);
            db.update("DELETE FROM user_reminder_settings WHERE user_id=?", actor);
            db.update("DELETE FROM account_status_actions WHERE user_id=?", actor);
            db.update("DELETE FROM account_change_requests WHERE user_id=?", actor);
        }
        for (var source : sources) {
            for (String table : List.of("review_followup_audit","review_appeal_supplements","review_reconsiderations")) {
                db.update("DELETE t FROM " + table + " t JOIN review_appeals a ON a.id=t.appeal_id WHERE a.team_id=?",
                    source.team());
            }
        }
    }
}
