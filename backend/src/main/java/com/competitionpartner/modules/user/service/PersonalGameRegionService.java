package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.mapper.GameCatalogMapper;
import com.competitionpartner.modules.matching.mapper.GamePlatformMapper;
import com.competitionpartner.modules.user.dto.PersonalGameDtos;
import com.competitionpartner.modules.user.dto.PersonalGameRegionDtos.*;
import com.competitionpartner.modules.user.mapper.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PersonalGameRegionService {
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final PersonalGameRegionMapper preferences;
    private final GameCatalogMapper games;
    private final GamePlatformMapper platforms;
    private final Clock clock;

    public PersonalGameRegionService(AccountService accounts, UserBlockMapper users,
            PersonalGameRegionMapper preferences, GameCatalogMapper games, GamePlatformMapper platforms, Clock clock) {
        this.accounts=accounts; this.users=users; this.preferences=preferences; this.games=games; this.platforms=platforms; this.clock=clock;
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor, int page) {
        accounts.me(actor);
        if (page<1) throw invalid();
        return new Page(preferences.contexts(actor,((long)page-1)*20).stream()
                .map(platformId->view(actor,platformId)).toList(),page,20,preferences.contextCount(actor));
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Preference read(long actor, long platformId) {
        accounts.me(actor);
        requireOwnContext(actor, platformId);
        return view(actor, platformId);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Preference save(long actor, long platformId, Update input) {
        // The same account lock also serializes changes to the parent platformId preference.
        if (users.lockUser(actor)==null)
            throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","账号不可用");
        accounts.me(actor);
        var ids=validate(input);
        requireOwnContext(actor, platformId);
        var current=preferences.find(actor,platformId);
        long version=current==null?0:current.version();
        if (version==Long.MAX_VALUE || version!=input.expectedVersion()) throw changed();

        // Clearing remains possible after removal/disablement. Other saves require a current selection.
        if (input.mode()!=Mode.UNKNOWN) {
            if (!preferences.selected(actor,platformId)) throw unavailable();
            var context=preferences.parent(platformId);
            var parent=games.selectionLock(Long.parseLong(context.gameId()));
            if (parent==null || !parent.enabled) throw unavailable();
            var platform=platforms.selectionLock(Long.parseLong(context.gameId()),platformId);
            if(platform==null || !platform.enabled) throw unavailable();
            for(long id:ids) if(!Boolean.TRUE.equals(preferences.selectionLock(platformId,id))) throw unavailable();
        }
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (current==null) preferences.insert(actor,platformId,input.mode(),now);
        else if (preferences.update(actor,platformId,version,input.mode(),now)!=1) throw changed();
        preferences.clear(actor,platformId);
        for (long id:ids) preferences.add(actor,platformId,id);
        return view(actor,platformId);
    }

    private TreeSet<Long> validate(Update input) {
        if (input==null || input.expectedVersion()==null || input.expectedVersion()<0
                || input.mode()==null || input.regionIds()==null || input.regionIds().size()>5) throw invalid();
        var ids=new TreeSet<Long>();
        for (var id:input.regionIds()) {
            try {
                if (id==null || !id.matches("[1-9][0-9]{0,18}") || !ids.add(Long.parseLong(id))) throw invalid();
            } catch (NumberFormatException e) { throw invalid(); }
        }
        if (input.mode()==Mode.SELECTED ? ids.isEmpty() : !ids.isEmpty()) throw invalid();
        return ids;
    }

    private void requireOwnContext(long actor, long platformId) {
        // An arbitrary route cannot probe an unselected, never-saved dictionary entry.
        if (preferences.find(actor,platformId)==null && !preferences.selected(actor,platformId)) throw missing();
    }

    private Preference view(long actor, long platformId) {
        var row=preferences.find(actor,platformId);
        var parent=preferences.parent(platformId);
        if (parent==null) throw missing();
        var item=parent;
        return new Preference(row==null?0:row.version(),row==null?Mode.UNKNOWN:row.mode(),item,
                preferences.selected(actor,platformId),row==null?List.of():preferences.choices(actor,platformId));
    }
    private static ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND,"GAME_REGION_PREFERENCE_NOT_FOUND","本人未选择该平台，也没有已保存的区服意愿"); }
    private static ApiException changed() { return new ApiException(HttpStatus.CONFLICT,"GAME_REGION_PREFERENCE_CHANGED","区服意愿已变化，请重新读取核对"); }
    private static ApiException unavailable() { return new ApiException(HttpStatus.CONFLICT,"GAME_REGION_UNAVAILABLE","游戏或平台未选中，或游戏/平台/区服已不可用，请重新选择或清空"); }
    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST,"GAME_REGION_PREFERENCE_INVALID","请选择未填写、该平台暂无愿意参与的区服或1至5个不重复的区服"); }
}
