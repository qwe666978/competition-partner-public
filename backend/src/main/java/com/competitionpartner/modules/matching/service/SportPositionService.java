package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.SportPositionDtos.*;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import com.competitionpartner.modules.matching.mapper.SportPositionMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class SportPositionService {
    private final SportPositionMapper positions;
    private final SportCatalogMapper sports;
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final Clock clock;

    public SportPositionService(SportPositionMapper positions, SportCatalogMapper sports,
                                AccountService accounts, UserBlockMapper users, Clock clock) {
        this.positions = positions;
        this.sports = sports;
        this.accounts = accounts;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PublicPage list(long sport, int page, int size, String keyword) {
        String q = query(page, size, keyword);
        var parent = sports.find(sport);
        // A disabled parent is not exposed by the public dictionary.
        if (parent == null || !parent.enabled) throw missing();
        return new PublicPage(positions.list(sport, false, q, size, ((long) page - 1) * size)
                .stream().map(r -> new Position(r.id.toString(), r.code, r.name)).toList(),
                page, size, positions.count(sport, false, q));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminPage adminList(long actor, long sport, int page, int size, String keyword) {
        admin(actor);
        String q = query(page, size, keyword);
        if (sports.find(sport) == null) throw missing();
        return new AdminPage(positions.list(sport, true, q, size, ((long) page - 1) * size)
                .stream().map(SportPositionService::view).toList(),
                page, size, positions.count(sport, true, q));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminPosition create(long actor, long sport, Create input) {
        lockParent(actor, sport);
        var row = new SportPositionMapper.Row();
        row.sportId = sport;
        row.code = code(input.code());
        row.name = name(input.name());
        String why = reason(input.reason());
        Instant now = now();
        try {
            positions.insert(row, now);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "SPORT_POSITION_DUPLICATE",
                    "该运动项目内的位置编码已存在，停用编码也不能复用");
        }
        row.version = 1;
        row.enabled = false;
        audit(row, actor, "CREATED", why, now);
        return view(row);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminPosition rename(long actor, long sport, long id, NameUpdate input) {
        lockParent(actor, sport);
        var row = current(sport, id, input.expectedVersion());
        String label = name(input.name());
        String why = reason(input.reason());
        Instant now = now();
        if (positions.rename(sport, id, row.version, label, now) != 1) throw changed();
        row.name = label;
        row.version++;
        audit(row, actor, "RENAMED", why, now);
        return view(row);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminPosition state(long actor, long sport, long id, StateUpdate input) {
        lockParent(actor, sport);
        var row = current(sport, id, input.expectedVersion());
        if (input.enabled() == null) throw invalid();
        String why = reason(input.reason());
        Instant now = now();
        if (positions.state(sport, id, row.version, input.enabled(), now) != 1) throw changed();
        row.enabled = input.enabled();
        row.version++;
        audit(row, actor, row.enabled ? "ENABLED" : "DISABLED", why, now);
        return view(row);
    }

    private void lockParent(long actor, long sport) {
        if (users.lockUser(actor) == null)
            throw new ApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_UNAVAILABLE", "账号不可用");
        admin(actor);
        // Lock order: actor, shared parent, position. Parent updates wait for this transaction.
        if (sports.selectionLock(sport) == null) throw missing();
    }

    private void admin(long actor) {
        if (!accounts.me(actor).roles().contains("ADMIN"))
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "只有管理员可以维护运动位置");
    }

    private SportPositionMapper.Row current(long sport, long id, Long version) {
        var row = positions.lock(sport, id);
        if (row == null) throw missing();
        if (version == null || version < 1) throw invalid();
        if (version != row.version || row.version == Long.MAX_VALUE) throw changed();
        return row;
    }

    private void audit(SportPositionMapper.Row row, long actor, String action, String why, Instant now) {
        if (positions.event(row, actor, action, why, now) != 1)
            throw new IllegalStateException("Sport position audit was not recorded");
    }

    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }

    private static AdminPosition view(SportPositionMapper.Row row) {
        return new AdminPosition(row.id.toString(), Long.toString(row.sportId), row.code,
                row.name, row.enabled, row.version);
    }

    public static String code(String value) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{1,39}")) throw invalid();
        return value;
    }

    public static String name(String value) {
        if (value == null) throw invalid();
        String label = value.strip();
        if (label.isEmpty() || label.length() > 60 || label.codePoints().anyMatch(
                c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT)) throw invalid();
        return label;
    }

    private static String reason(String value) {
        if (value == null || value.length() > 400 || value.strip().isEmpty()) throw invalid();
        return value.strip();
    }

    private static String query(int page, int size, String keyword) {
        if (page < 1 || size < 1 || size > 50 || keyword == null || keyword.length() > 60) throw invalid();
        return keyword.strip();
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "SPORT_POSITION_INVALID", "请核对位置编码、名称、理由或查询参数");
    }
    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "未找到可访问的运动项目或位置");
    }
    private static ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT, "SPORT_POSITION_CHANGED", "位置版本已变化，请重新读取");
    }
}
