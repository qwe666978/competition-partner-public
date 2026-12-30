package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.mapper.GameCatalogMapper;
import com.competitionpartner.modules.matching.mapper.GamePlatformMapper;
import com.competitionpartner.modules.user.dto.PersonalGameDtos;
import com.competitionpartner.modules.user.dto.PersonalGamePlatformDtos.*;
import com.competitionpartner.modules.user.mapper.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PersonalGamePlatformService {
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final PersonalGamePlatformMapper preferences;
    private final GameCatalogMapper games;
    private final GamePlatformMapper platforms;
    private final Clock clock;

    public PersonalGamePlatformService(AccountService accounts, UserBlockMapper users,
            PersonalGamePlatformMapper preferences, GameCatalogMapper games, GamePlatformMapper platforms, Clock clock) {
        this.accounts=accounts; this.users=users; this.preferences=preferences; this.games=games; this.platforms=platforms; this.clock=clock;
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor, int page) {
        accounts.me(actor);
        if (page<1) throw invalid();
        return new Page(preferences.contexts(actor,((long)page-1)*20).stream()
                .map(game->view(actor,game)).toList(),page,20,preferences.contextCount(actor));
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Preference read(long actor, long game) {
        accounts.me(actor);
        requireOwnContext(actor, game);
        return view(actor, game);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Preference save(long actor, long game, Update input) {
        // The same account lock also serializes changes to the parent game preference.
        if (users.lockUser(actor)==null)
            throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","账号不可用");
        accounts.me(actor);
        var ids=validate(input);
        requireOwnContext(actor, game);
        var current=preferences.find(actor,game);
        long version=current==null?0:current.version();
        if (version==Long.MAX_VALUE || version!=input.expectedVersion()) throw changed();

        // Clearing remains possible after removal/disablement. Other saves require a current selection.
        if (input.mode()!=Mode.UNKNOWN) {
            if (!preferences.gameSelected(actor,game)) throw unavailable();
            var parent=games.selectionLock(game);
            if (parent==null || !parent.enabled) throw unavailable();
            for (long id:ids) {
                var platform=platforms.selectionLock(game,id);
                if (platform==null || !platform.enabled) throw unavailable();
            }
        }
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (current==null) preferences.insert(actor,game,input.mode(),now);
        else if (preferences.update(actor,game,version,input.mode(),now)!=1) throw changed();
        preferences.clear(actor,game);
        for (long id:ids) preferences.add(actor,game,id);
        return view(actor,game);
    }

    private TreeSet<Long> validate(Update input) {
        if (input==null || input.expectedVersion()==null || input.expectedVersion()<0
                || input.mode()==null || input.platformIds()==null || input.platformIds().size()>5) throw invalid();
        var ids=new TreeSet<Long>();
        for (var id:input.platformIds()) {
            try {
                if (id==null || !id.matches("[1-9][0-9]{0,18}") || !ids.add(Long.parseLong(id))) throw invalid();
            } catch (NumberFormatException e) { throw invalid(); }
        }
        if (input.mode()==Mode.SELECTED ? ids.isEmpty() : !ids.isEmpty()) throw invalid();
        return ids;
    }

    private void requireOwnContext(long actor, long game) {
        // An arbitrary route cannot probe an unselected, never-saved dictionary entry.
        if (preferences.find(actor,game)==null && !preferences.gameSelected(actor,game)) throw missing();
    }

    private Preference view(long actor, long game) {
        var row=preferences.find(actor,game);
        var parent=games.find(game);
        if (parent==null) throw missing();
        var item=new PersonalGameDtos.Game(parent.id.toString(),parent.code,parent.name,parent.enabled);
        return new Preference(row==null?0:row.version(),row==null?Mode.UNKNOWN:row.mode(),item,
                preferences.gameSelected(actor,game),row==null?List.of():preferences.choices(actor,game));
    }
    private static ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND,"GAME_PLATFORM_PREFERENCE_NOT_FOUND","本人未选择该游戏，也没有已保存的平台意愿"); }
    private static ApiException changed() { return new ApiException(HttpStatus.CONFLICT,"GAME_PLATFORM_PREFERENCE_CHANGED","平台意愿已变化，请重新读取核对"); }
    private static ApiException unavailable() { return new ApiException(HttpStatus.CONFLICT,"GAME_PLATFORM_UNAVAILABLE","游戏未选中或游戏/平台已不可用，请重新选择或清空"); }
    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST,"GAME_PLATFORM_PREFERENCE_INVALID","请选择未填写、该游戏暂无愿意使用的平台或1至5个不重复的平台"); }
}
