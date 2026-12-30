package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.GameRegionDtos.*;
import com.competitionpartner.modules.matching.mapper.GameCatalogMapper;
import com.competitionpartner.modules.matching.mapper.GameRegionMapper;
import com.competitionpartner.modules.matching.mapper.GamePlatformMapper;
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
public class GameRegionService {
    private final GameRegionMapper regions;
    private final GameCatalogMapper games;
    private final GamePlatformMapper platforms;
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final Clock clock;

    public GameRegionService(GameRegionMapper regions, GameCatalogMapper games, GamePlatformMapper platforms,
                                AccountService accounts, UserBlockMapper users, Clock clock) {
        this.regions = regions;
        this.games = games;
        this.platforms = platforms;
        this.accounts = accounts;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PublicPage list(long game, long platform, int page, int size, String keyword) {
        String q = query(page, size, keyword);
        var parent = games.find(game);
        // A disabled parent is not exposed by the public dictionary.
        if (parent == null || !parent.enabled) throw missing();
        var p = platforms.find(game, platform);
        if (p == null || !p.enabled) throw missing();
        return new PublicPage(regions.list(platform, false, q, size, ((long) page - 1) * size)
                .stream().map(r -> new Region(r.id.toString(), r.code, r.name)).toList(),
                page, size, regions.count(platform, false, q));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminPage adminList(long actor, long game, long platform, int page, int size, String keyword) {
        admin(actor);
        String q = query(page, size, keyword);
        if (games.find(game) == null || platforms.find(game, platform) == null) throw missing();
        return new AdminPage(regions.list(platform, true, q, size, ((long) page - 1) * size)
                .stream().map(r -> view(game, r)).toList(),
                page, size, regions.count(platform, true, q));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminRegion create(long actor, long game, long platform, Create input) {
        lockParent(actor, game, platform);
        var row = new GameRegionMapper.Row();
        row.platformId = platform;
        row.code = code(input.code());
        row.name = name(input.name());
        String why = reason(input.reason());
        Instant now = now();
        try {
            regions.insert(row, now);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "GAME_REGION_DUPLICATE",
                    "该游戏平台内的区服编码已存在，停用编码也不能复用");
        }
        row.version = 1;
        row.enabled = false;
        audit(row, actor, "CREATED", why, now);
        return view(game, row);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminRegion rename(long actor, long game, long platform, long id, NameUpdate input) {
        lockParent(actor, game, platform);
        var row = current(platform, id, input.expectedVersion());
        String label = name(input.name());
        String why = reason(input.reason());
        Instant now = now();
        if (regions.rename(platform, id, row.version, label, now) != 1) throw changed();
        row.name = label;
        row.version++;
        audit(row, actor, "RENAMED", why, now);
        return view(game, row);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminRegion state(long actor, long game, long platform, long id, StateUpdate input) {
        lockParent(actor, game, platform);
        var row = current(platform, id, input.expectedVersion());
        if (input.enabled() == null) throw invalid();
        String why = reason(input.reason());
        Instant now = now();
        if (regions.state(platform, id, row.version, input.enabled(), now) != 1) throw changed();
        row.enabled = input.enabled();
        row.version++;
        audit(row, actor, row.enabled ? "ENABLED" : "DISABLED", why, now);
        return view(game, row);
    }

    private void lockParent(long actor, long game, long platform) {
        if (users.lockUser(actor) == null)
            throw new ApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_UNAVAILABLE", "账号不可用");
        admin(actor);
        // Lock order: actor, shared game, shared platform, region. Parent updates wait for this transaction.
        if (games.selectionLock(game) == null || platforms.selectionLock(game, platform) == null) throw missing();
    }

    private void admin(long actor) {
        if (!accounts.me(actor).roles().contains("ADMIN"))
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "只有管理员可以维护游戏区服");
    }

    private GameRegionMapper.Row current(long platform, long id, Long version) {
        var row = regions.lock(platform, id);
        if (row == null) throw missing();
        if (version == null || version < 1) throw invalid();
        if (version != row.version || row.version == Long.MAX_VALUE) throw changed();
        return row;
    }

    private void audit(GameRegionMapper.Row row, long actor, String action, String why, Instant now) {
        if (regions.event(row, actor, action, why, now) != 1)
            throw new IllegalStateException("Game region audit was not recorded");
    }

    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }

    private static AdminRegion view(long game, GameRegionMapper.Row row) {
        return new AdminRegion(row.id.toString(), Long.toString(game), Long.toString(row.platformId), row.code,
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
        return new ApiException(HttpStatus.BAD_REQUEST, "GAME_REGION_INVALID", "请核对区服编码、名称、理由或查询参数");
    }
    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "未找到可访问的电竞游戏、平台或区服");
    }
    private static ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT, "GAME_REGION_CHANGED", "区服版本已变化，请重新读取");
    }
}
