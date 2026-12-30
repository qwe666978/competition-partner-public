package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.domain.RecruitmentSubmissionRow;
import com.competitionpartner.modules.team.domain.TeamRow;
import com.competitionpartner.modules.team.dto.RecruitmentReviewDtos.*;
import com.competitionpartner.modules.team.mapper.RecruitmentReviewMapper;
import com.competitionpartner.modules.team.mapper.TeamMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class RecruitmentReviewService {
    private static final String OPERATION = "TEAM_RECRUITMENT_CLAIM";
    private final RecruitmentReviewMapper reviews;
    private final TeamMapper teams;
    private final RecruitmentSubmissionService submissions;
    private final TeamCompetitionAccess competitions;
    private final AccountService accounts;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    public RecruitmentReviewService(RecruitmentReviewMapper reviews, TeamMapper teams,
            RecruitmentSubmissionService submissions, TeamCompetitionAccess competitions,
            AccountService accounts, NotificationService notifications, Clock clock) {
        this.reviews = reviews; this.teams = teams; this.submissions = submissions;
        this.competitions = competitions; this.accounts = accounts;
        this.notifications = notifications; this.clock = clock;
    }

    @Transactional(readOnly=true)
    public Page queue(long actor, int page, int size) {
        reviewer(actor);
        if (page < 1 || size < 1 || size > 50) invalid("页码从1开始，每页1至50条");
        var items = reviews.queue(actor, size, ((long)page - 1) * size).stream()
            .map(r -> new Item(r.id.toString(), Long.toString(r.teamId), Long.toString(r.scopeId),
                r.name, r.submittedVersion, r.reviewVersion, Objects.equals(r.claimedBy, actor), r.createdAt)).toList();
        return new Page(items, page, size, reviews.count(actor));
    }

    @Transactional(readOnly=true)
    public Detail detail(long actor, long id) {
        reviewer(actor);
        var row = reviews.read(id);
        if (row == null) missing();
        var team = reviews.team(row.teamId);
        eligible(actor, row, team);
        if (!"PENDING".equals(row.state) || !"ACTIVE".equals(team.lifecycle)
            || !Objects.equals(row.claimedBy, actor)) missing();
        return new Detail(submissions.snapshot(row), row.reviewVersion, row.claimedAt);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt claim(long actor, long id, String key, Claim input) {
        var context = lockForReview(actor,id);
        var team = context.team();
        var row = context.submission();
        if (key == null || !key.matches("[A-Za-z0-9_-]{16,100}")) invalid("请提供合法操作标识");
        var previous = teams.replay(actor, OPERATION, id, key);
        if (previous != null) {
            if (!hash(input).equals(previous.requestHash))
                throw new ApiException(HttpStatus.CONFLICT, "IDEMPOTENCY_CONFLICT", "同键不能用于不同请求");
            return json.readValue(previous.responseJson, Receipt.class);
        }
        if (!"PENDING".equals(row.state) || !"ACTIVE".equals(team.lifecycle)
            || row.reviewVersion != input.expectedVersion()
            || (row.claimedBy != null && !Objects.equals(row.claimedBy, actor))) conflict();
        if (row.claimedBy == null) {
            var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
            if (reviews.claim(id, actor, row.reviewVersion, now) != 1) conflict();
            row.reviewVersion++;
            reviews.event(id, actor, row.reviewVersion, now);
            notifications.publishRecruitmentAssignment(actor, row.scopeId, row.competitionRevisionId, id);
        }
        var receipt = new Receipt(Long.toString(id), row.reviewVersion, "PENDING", true);
        teams.remember(actor, OPERATION, id, key, hash(input), json.writeValueAsString(receipt));
        return receipt;
    }

    public record LockedReview(RecruitmentSubmissionRow submission, TeamRow team) {}

    /** Internal business boundary shared by claim and decision; both use the same lock order. */
    @Transactional(propagation=Propagation.MANDATORY)
    public LockedReview lockForReview(long actor, long id) {
        reviewer(actor);
        var initial = reviews.read(id);
        if (initial == null) missing();
        competitions.lock(initial.scopeId);
        if (teams.lockUser(actor) == null) missing();
        reviewer(actor);
        var team = reviews.lockTeam(initial.teamId);
        var row = reviews.read(id);
        eligible(actor,row,team);
        return new LockedReview(row,team);
    }

    private void reviewer(long actor) {
        var roles = accounts.me(actor).roles();
        if (!roles.contains("MODERATOR") && !roles.contains("ADMIN"))
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "无权审核招募");
    }

    private void eligible(long actor, RecruitmentSubmissionRow row, TeamRow team) {
        if (row == null || team == null || row.submittedBy == actor || team.captainId == actor
            || reviews.membership(row.teamId, actor) > 0) missing();
    }

    private String hash(Object input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    private static void invalid(String message) { throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message); }
    private static void missing() { throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "未找到可访问的招募任务"); }
    private static void conflict() { throw new ApiException(HttpStatus.CONFLICT, "RECRUITMENT_REVIEW_CONFLICT", "任务状态或审核版本已变化，请重新读取"); }
}
