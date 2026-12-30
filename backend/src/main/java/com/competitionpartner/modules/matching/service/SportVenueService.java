package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.SportVenueDtos.*;
import com.competitionpartner.modules.matching.mapper.CityCatalogMapper;
import com.competitionpartner.modules.matching.mapper.SportVenueMapper;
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
public class SportVenueService {
    private final SportVenueMapper venues;
    private final CityCatalogMapper cities;
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final Clock clock;

    public SportVenueService(SportVenueMapper venues, CityCatalogMapper cities,
                                AccountService accounts, UserBlockMapper users, Clock clock) {
        this.venues = venues;
        this.cities = cities;
        this.accounts = accounts;
        this.users = users;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PublicPage list(long city, int page, int size, String keyword) {
        String q = query(page, size, keyword);
        var parent = cities.find(city);
        // A disabled parent is not exposed by the public dictionary.
        if (parent == null || !parent.enabled) throw missing();
        return new PublicPage(venues.list(city, false, q, size, ((long) page - 1) * size)
                .stream().map(r -> new Venue(r.id.toString(), r.code, r.name)).toList(),
                page, size, venues.count(city, false, q));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminPage adminList(long actor, long city, int page, int size, String keyword) {
        admin(actor);
        String q = query(page, size, keyword);
        if (cities.find(city) == null) throw missing();
        return new AdminPage(venues.list(city, true, q, size, ((long) page - 1) * size)
                .stream().map(SportVenueService::view).toList(),
                page, size, venues.count(city, true, q));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminVenue create(long actor, long city, Create input) {
        lockParent(actor, city);
        var row = new SportVenueMapper.Row();
        row.cityId = city;
        row.code = code(input.code());
        row.name = name(input.name());
        String why = reason(input.reason());
        Instant now = now();
        try {
            venues.insert(row, now);
        } catch (DuplicateKeyException e) {
            throw new ApiException(HttpStatus.CONFLICT, "SPORT_VENUE_DUPLICATE",
                    "该城市内的场地编码已存在，停用编码也不能复用");
        }
        row.version = 1;
        row.enabled = false;
        audit(row, actor, "CREATED", why, now);
        return view(row);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminVenue rename(long actor, long city, long id, NameUpdate input) {
        lockParent(actor, city);
        var row = current(city, id, input.expectedVersion());
        String label = name(input.name());
        String why = reason(input.reason());
        Instant now = now();
        if (venues.rename(city, id, row.version, label, now) != 1) throw changed();
        row.name = label;
        row.version++;
        audit(row, actor, "RENAMED", why, now);
        return view(row);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AdminVenue state(long actor, long city, long id, StateUpdate input) {
        lockParent(actor, city);
        var row = current(city, id, input.expectedVersion());
        if (input.enabled() == null) throw invalid();
        String why = reason(input.reason());
        Instant now = now();
        if (venues.state(city, id, row.version, input.enabled(), now) != 1) throw changed();
        row.enabled = input.enabled();
        row.version++;
        audit(row, actor, row.enabled ? "ENABLED" : "DISABLED", why, now);
        return view(row);
    }

    private void lockParent(long actor, long city) {
        if (users.lockUser(actor) == null)
            throw new ApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_UNAVAILABLE", "账号不可用");
        admin(actor);
        // Lock order: actor, shared parent, venue. Parent updates wait for this transaction.
        if (cities.selectionLock(city) == null) throw missing();
    }

    private void admin(long actor) {
        if (!accounts.me(actor).roles().contains("ADMIN"))
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "只有管理员可以维护体育场地");
    }

    private SportVenueMapper.Row current(long city, long id, Long version) {
        var row = venues.lock(city, id);
        if (row == null) throw missing();
        if (version == null || version < 1) throw invalid();
        if (version != row.version || row.version == Long.MAX_VALUE) throw changed();
        return row;
    }

    private void audit(SportVenueMapper.Row row, long actor, String action, String why, Instant now) {
        if (venues.event(row, actor, action, why, now) != 1)
            throw new IllegalStateException("Sport venue audit was not recorded");
    }

    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }

    private static AdminVenue view(SportVenueMapper.Row row) {
        return new AdminVenue(row.id.toString(), Long.toString(row.cityId), row.code,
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
        return new ApiException(HttpStatus.BAD_REQUEST, "SPORT_VENUE_INVALID", "请核对场地编码、名称、理由或查询参数");
    }
    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "未找到可访问的城市或场地");
    }
    private static ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT, "SPORT_VENUE_CHANGED", "场地版本已变化，请重新读取");
    }
}
