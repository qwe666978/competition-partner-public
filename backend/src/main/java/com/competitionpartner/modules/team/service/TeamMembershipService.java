package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.domain.TeamMembershipRow;
import com.competitionpartner.modules.team.dto.TeamMembershipDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class TeamMembershipService {
    private final AccountService accounts;
    private final TeamCompetitionAccess competitions;
    private final TeamMembershipMapper members;
    private final TeamMapper teams;
    private final TeamApplicationMapper applications;
    private final TeamJoinMapper joins;
    private final NotificationService notifications;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();

    public TeamMembershipService(AccountService accounts, TeamCompetitionAccess competitions,
        TeamMembershipMapper members, TeamMapper teams, TeamApplicationMapper applications,
        TeamJoinMapper joins, NotificationService notifications, Clock clock) {
        this.accounts = accounts;
        this.competitions = competitions;
        this.members = members;
        this.teams = teams;
        this.applications = applications;
        this.joins = joins;
        this.notifications = notifications;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public OwnPage list(long actor, int page, int size) {
        accounts.me(actor);
        validatePage(page, size);
        var items = members.list(actor, size, ((long) page - 1) * size).stream()
            .map(TeamMembershipService::ownView).toList();
        return new OwnPage(items, page, size, members.count(actor));
    }

    @Transactional(readOnly = true)
    public OwnItem detail(long actor, long id) {
        accounts.me(actor);
        return ownView(requireOwn(actor, id));
    }

    @Transactional(readOnly = true)
    public Roster roster(long actor, long team, int page, int size) {
        accounts.me(actor);
        validatePage(page, size);
        // Both authorization and rows use this transaction's repeatable-read snapshot.
        var viewer = members.viewer(actor, team);
        if (viewer == null) throw missing();
        var items = members.roster(team, size, ((long) page - 1) * size).stream()
            .map(row -> new Member(Long.toString(row.id), Long.toString(row.userId), row.nickname,
                row.userId == row.captainId ? "CAPTAIN" : "MEMBER",
                row.positionId == null ? null : row.positionId.toString(), row.joinedAt)).toList();
        return new Roster(Long.toString(team), viewer.teamVersion, viewer.userId == viewer.captainId, items, page, size, members.rosterCount(team));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Receipt leave(long actor, long id, String key, Leave input) {
        accounts.me(actor);
        var known = requireOwn(actor, id);
        // Same scope -> user -> team order as creation/approval. Never require public recruitment to leave.
        competitions.lock(known.scopeId);
        if (teams.lockUser(actor) == null) throw missing();
        var team = applications.lockContext(known.teamId);
        var membership = members.lockOwn(actor, id);
        if (team == null || membership == null) throw missing();

        if (key == null || !key.matches("[A-Za-z0-9_-]{16,100}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请提供合法操作标识");
        }
        String digest = hash(input);
        var old = teams.replay(actor, "TEAM_MEMBER_LEAVE", id, key);
        if (old != null) {
            if (!digest.equals(old.requestHash)) {
                throw conflict("IDEMPOTENCY_CONFLICT", "同一操作标识不能用于不同请求");
            }
            return json.readValue(old.responseJson, Receipt.class);
        }
        if (team.captainId() == actor) {
            throw conflict("CAPTAIN_CANNOT_LEAVE", "队长须先完成转让或明确解散，不能直接退出");
        }
        if (!"ACTIVE".equals(team.lifecycle()) || team.version() != input.expectedTeamVersion()
            || membership.leftAt != null) {
            throw conflict("MEMBERSHIP_CHANGED", "成员关系或团队版本已变化，请重新读取");
        }
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        String reason = input.reasonCode().name() + ": " + input.reasonCode().description();
        if (members.release(actor, team.id(), id) != 1 || members.exit(actor, id, now, reason) != 1
            || joins.advance(team.id(), team.version()) != 1) {
            throw conflict("MEMBERSHIP_CHANGED", "成员关系已变化");
        }
        teams.event(team.id(), actor, "EXITED", team.version() + 1, reason);
        notifications.publishMemberExit(actor, known.scopeId, known.creationRevisionId, known.teamId, id, false);
        notifications.publishMemberExit(team.captainId(), known.scopeId, known.creationRevisionId, known.teamId, id, true);
        var result = new Receipt(Long.toString(id), Long.toString(team.id()), team.version() + 1, "EXITED");
        // Target the historical membership, so a stale retry can never exit a later rejoin.
        teams.remember(actor, "TEAM_MEMBER_LEAVE", id, key, digest, json.writeValueAsString(result));
        return result;
    }

    private TeamMembershipRow requireOwn(long actor, long id) {
        var row = members.own(actor, id);
        if (row == null) throw missing();
        return row;
    }

    private static OwnItem ownView(TeamMembershipRow row) {
        return new OwnItem(Long.toString(row.id), Long.toString(row.teamId), Long.toString(row.scopeId),
            row.positionId == null ? null : row.positionId.toString(), row.roleSnapshot, row.userId == row.captainId, row.lifecycle, row.teamVersion,
            row.leftAt == null ? "ACTIVE" : row.endAction, row.joinedAt, row.leftAt, row.endReason);
    }

    private String hash(Object input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(json.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static void validatePage(int page, int size) {
        if (page < 1 || size < 1 || size > 50) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "页码须从1开始，每页1至50条");
        }
    }
    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "未找到可访问的成员关系或团队");
    }
    private static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message);
    }
}
