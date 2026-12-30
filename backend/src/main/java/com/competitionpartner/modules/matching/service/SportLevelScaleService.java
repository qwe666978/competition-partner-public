package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.*;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import com.competitionpartner.modules.matching.mapper.SportLevelScaleMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class SportLevelScaleService {
    private final SportLevelScaleMapper scales;
    private final SportCatalogMapper sports;
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final Clock clock;

    public SportLevelScaleService(SportLevelScaleMapper scales, SportCatalogMapper sports,
                                 AccountService accounts, UserBlockMapper users, Clock clock) {
        this.scales = scales; this.sports = sports; this.accounts = accounts;
        this.users = users; this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminPage list(long actor, long sport, int page, int size, String keyword) {
        admin(actor);
        if (page < 1 || size < 1 || size > 50 || keyword == null || keyword.length() > 60) throw invalid();
        if (sports.find(sport) == null) throw missing();
        String q = keyword.strip();
        return new AdminPage(scales.list(sport, q, size, ((long) page - 1) * size).stream()
                .map(SportLevelScaleService::summary).toList(), page, size, scales.count(sport, q));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Detail detail(long actor, long sport, long id) {
        admin(actor);
        var row = scales.find(sport, id);
        if (row == null) throw missing();
        return view(row);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Detail create(long actor, long sport, Create input) {
        lockParent(actor, sport);
        Create definition = definition(input);
        var row = new SportLevelScaleMapper.Row();
        row.sportId = sport; row.code = definition.code(); row.name = definition.name();
        row.levelCount = definition.levels().size(); row.version = 1; row.enabled = false;
        Instant now = now();
        try { scales.insert(row, now); }
        catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "SPORT_LEVEL_SCALE_DUPLICATE", "该项目内量表编码已存在，停用后也不能复用");
        }
        // Order is assigned by the server; callers cannot supply or overwrite indexes.
        for (int i = 0; i < row.levelCount; i++) {
            var level = definition.levels().get(i);
            if (scales.level(row.id, i, level.code(), level.name()) != 1)
                throw new IllegalStateException("Sport level was not recorded");
        }
        audit(row, actor, "CREATED", definition.reason(), now);
        return view(row);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Detail state(long actor, long sport, long id, StateUpdate input) {
        lockParent(actor, sport);
        var row = scales.lock(sport, id);
        if (row == null) throw missing();
        if (input == null || input.expectedVersion() == null || input.expectedVersion() < 1 || input.enabled() == null) throw invalid();
        if (input.expectedVersion() != row.version || row.version == Long.MAX_VALUE)
            throw new ApiException(HttpStatus.CONFLICT, "SPORT_LEVEL_SCALE_CHANGED", "量表状态版本已变化，请重新读取");
        String why = reason(input.reason());
        if (input.enabled()) {
            Long active = scales.active(sport);
            if (active != null && active.longValue() != id) throw activeConflict();
            var levels = scales.levels(id);
            if (levels.size() != row.levelCount) throw incomplete();
            for (int i = 0; i < levels.size(); i++) if (levels.get(i).index() != i) throw incomplete();
        }
        Instant now = now();
        try {
            if (scales.state(sport, id, row.version, input.enabled(), now) != 1)
                throw new IllegalStateException("Sport scale state was not recorded");
        } catch (DuplicateKeyException e) { throw activeConflict(); }
        row.enabled = input.enabled(); row.version++;
        audit(row, actor, row.enabled ? "ENABLED" : "DISABLED", why, now);
        return view(row);
    }

    private void lockParent(long actor, long sport) {
        if (users.lockUser(actor) == null)
            throw new ApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_UNAVAILABLE", "账号不可用");
        admin(actor);
        // Actor -> exclusive sport -> scale. Serializes all versions of the same sport.
        if (sports.lock(sport) == null) throw missing();
    }

    private void admin(long actor) {
        if (!accounts.me(actor).roles().contains("ADMIN"))
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "只有管理员可以维护运动水平量表");
    }

    private void audit(SportLevelScaleMapper.Row row, long actor, String action, String why, Instant now) {
        if (scales.event(row, actor, action, why, now) != 1)
            throw new IllegalStateException("Sport scale audit was not recorded");
    }

    private Detail view(SportLevelScaleMapper.Row row) {
        return new Detail(row.id.toString(), Long.toString(row.sportId), row.code, row.name,
                row.levelCount, row.enabled, row.version, scales.levels(row.id));
    }
    private static Summary summary(SportLevelScaleMapper.Row row) {
        return new Summary(row.id.toString(), Long.toString(row.sportId), row.code, row.name,
                row.levelCount, row.enabled, row.version);
    }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }

    public static Create definition(Create input) {
        if (input == null || input.levels() == null || input.levels().size() < 2 || input.levels().size() > 20) throw invalid();
        var codes = new HashSet<String>();
        var levels = new ArrayList<LevelInput>();
        for (var level : input.levels()) {
            if (level == null || !codes.add(code(level.code()))) throw invalid();
            levels.add(new LevelInput(level.code(), label(level.name())));
        }
        return new Create(code(input.code()), label(input.name()), List.copyOf(levels), reason(input.reason()));
    }
    private static String code(String value) {
        if (value == null || !value.matches("[A-Z][A-Z0-9_]{1,39}")) throw invalid();
        return value;
    }
    private static String label(String value) {
        if (value == null) throw invalid();
        String text = value.strip();
        if (text.isEmpty() || text.length() > 60 || text.codePoints().anyMatch(
                c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT)) throw invalid();
        return text;
    }
    private static String reason(String value) {
        if (value == null || value.length() > 400 || value.strip().isEmpty()) throw invalid();
        return value.strip();
    }
    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "SPORT_LEVEL_SCALE_INVALID", "请核对量表、2～20个有序等级、理由或查询参数");
    }
    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "未找到可访问的运动项目或水平量表");
    }
    private static ApiException activeConflict() {
        return new ApiException(HttpStatus.CONFLICT, "SPORT_LEVEL_SCALE_ACTIVE", "该项目已有启用量表，请先明确停用原版");
    }
    private static ApiException incomplete() {
        return new ApiException(HttpStatus.CONFLICT, "SPORT_LEVEL_SCALE_INCOMPLETE", "量表等级不完整，不能启用");
    }
}
