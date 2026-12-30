package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.EvidenceDecisionDtos.*;
import com.competitionpartner.modules.resume.mapper.EvidenceAccessMapper;
import com.competitionpartner.modules.resume.mapper.EvidenceDecisionMapper;
import com.competitionpartner.modules.notification.service.NotificationService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EvidenceDecisionService {
    private final EvidenceTaskAuthorization authorization;
    private final EvidenceDecisionMapper decisions;
    private final EvidenceAccessMapper access;
    private final Clock clock;
    private final NotificationService notifications;

    public EvidenceDecisionService(EvidenceTaskAuthorization authorization, EvidenceDecisionMapper decisions,
                                   EvidenceAccessMapper access, Clock clock, NotificationService notifications) {
        this.authorization = authorization;
        this.decisions = decisions;
        this.access = access;
        this.clock = clock;
        this.notifications = notifications;
    }

    public static String validate(Decide input, String key) {
        if (key == null || !key.matches("[A-Za-z0-9_-]{16,100}") || input == null
            || input.expectedRequestVersion() == null || input.expectedRequestVersion() < 1
            || input.expectedRequestVersion() >= 9007199254740991L
            || !("APPROVED".equals(input.decision()) || "REJECTED".equals(input.decision()))
            || input.note() == null) throw invalid();
        String note = input.note().strip();
        if (note.codePointCount(0, note.length()) > 1000
            || note.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c))
            || note.codePoints().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t')) throw invalid();
        return note;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt decide(long actor, String id, String key, Decide input) {
        String note = validate(input, key);
        var row = authorization.lock(actor, id);
        if (!Objects.equals(row.reviewerId(), actor)) throw EvidenceTaskAuthorization.missing();
        String hash = PrivateEvidenceStore.digest((id + ":" + input.expectedRequestVersion() + ":"
            + input.decision() + ":" + note).getBytes(StandardCharsets.UTF_8));
        var previous = decisions.receipt(actor, key);
        if (previous != null) {
            if (!previous.requestHash().equals(hash)) {
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "操作键已用于不同审核结论");
            }
            // A historical receipt never grants access to closed task content or files.
            return previous.receipt();
        }
        if (!"PENDING".equals(row.status()) || row.version() != input.expectedRequestVersion()) throw changed();
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (decisions.close(id, actor, row.version(), input.decision()) != 1) throw changed();
        var receipt = new Receipt(id, row.version() + 1, input.decision(), now);
        decisions.insert(id, actor, receipt.requestVersion(), input.decision(), note, now);
        access.audit(id, actor, "DECIDE", null, now);
        notifications.publishEvidenceDecision(row.ownerId(),row.experienceId(),row.contentVersion(),id);
        decisions.remember(actor, key, hash, receipt);
        return receipt;
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "EVIDENCE_DECISION_INVALID", "请核对申请状态版本、通过或驳回、1～1000字说明及操作键");
    }
    private static ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT, "EVIDENCE_REVIEW_CHANGED", "申请已变化或结案，请重新读取");
    }
}
