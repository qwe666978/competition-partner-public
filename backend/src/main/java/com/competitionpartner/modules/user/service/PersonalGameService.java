package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.mapper.GameCatalogMapper;
import com.competitionpartner.modules.user.dto.PersonalGameDtos.*;
import com.competitionpartner.modules.user.mapper.PersonalGameMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TreeSet;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PersonalGameService {
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final PersonalGameMapper preferences;
    private final GameCatalogMapper games;
    private final Clock clock;

    public PersonalGameService(AccountService accounts, UserBlockMapper users,
            PersonalGameMapper preferences, GameCatalogMapper games, Clock clock) {
        this.accounts = accounts;
        this.users = users;
        this.preferences = preferences;
        this.games = games;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Preference read(long actor) {
        accounts.me(actor);
        return view(actor);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Preference save(long actor, Update input) {
        // The account lock also serializes concurrent first saves, before a preference row exists.
        if (users.lockUser(actor) == null)
            throw new ApiException(HttpStatus.UNAUTHORIZED, "ACCOUNT_UNAVAILABLE", "账号不可用");
        accounts.me(actor);
        var ids = validatedIds(input);
        var current = preferences.find(actor);
        long version = current == null ? 0 : current.version();
        if (version == Long.MAX_VALUE || version != input.expectedVersion()) throw changed();

        // Stable order and shared locks prevent a game from being disabled during validation/save.
        for (long id : ids) {
            var game = games.selectionLock(id);
            if (game == null || !game.enabled)
                throw new ApiException(HttpStatus.CONFLICT, "GAME_UNAVAILABLE", "所选游戏已不可用，请重新选择或清空意愿");
        }
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (current == null) preferences.insert(actor, input.mode(), now);
        else if (preferences.update(actor, version, input.mode(), now) != 1) throw changed();
        preferences.clear(actor);
        for (long id : ids) preferences.add(actor, id);
        return view(actor);
    }

    private static TreeSet<Long> validatedIds(Update input) {
        if (input == null || input.expectedVersion() == null || input.expectedVersion() < 0
                || input.mode() == null || input.gameIds() == null || input.gameIds().size() > 5)
            throw invalid();
        var ids = new TreeSet<Long>();
        for (var id : input.gameIds()) {
            try {
                if (id == null || !id.matches("[1-9][0-9]{0,18}") || !ids.add(Long.parseLong(id)))
                    throw invalid();
            } catch (NumberFormatException e) { throw invalid(); }
        }
        if (input.mode() == Mode.SELECTED ? ids.isEmpty() : !ids.isEmpty()) throw invalid();
        return ids;
    }

    private Preference view(long actor) {
        var row = preferences.find(actor);
        return row == null ? new Preference(0, Mode.UNKNOWN, List.of())
                : new Preference(row.version(), row.mode(), preferences.choices(actor));
    }
    private static ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT, "GAME_PREFERENCE_CHANGED", "游戏参与意愿已变化，请重新读取核对");
    }
    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "GAME_PREFERENCE_INVALID", "请选择未填写、暂无意愿或1至5个不重复的游戏");
    }
}
