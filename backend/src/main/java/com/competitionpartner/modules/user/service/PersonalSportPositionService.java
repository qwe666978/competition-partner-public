package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import com.competitionpartner.modules.user.dto.PersonalSportDtos;
import com.competitionpartner.modules.user.dto.PersonalSportPositionDtos.*;
import com.competitionpartner.modules.user.mapper.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PersonalSportPositionService {
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final PersonalSportPositionMapper preferences;
    private final SportCatalogMapper sports;
    private final Clock clock;

    public PersonalSportPositionService(AccountService accounts, UserBlockMapper users,
            PersonalSportPositionMapper preferences, SportCatalogMapper sports, Clock clock) {
        this.accounts=accounts; this.users=users; this.preferences=preferences; this.sports=sports; this.clock=clock;
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor, int page) {
        accounts.me(actor);
        if (page<1) throw invalid();
        return new Page(preferences.contexts(actor,((long)page-1)*20).stream()
                .map(sport->view(actor,sport)).toList(),page,20,preferences.contextCount(actor));
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Preference read(long actor, long sport) {
        accounts.me(actor);
        requireOwnContext(actor, sport);
        return view(actor, sport);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Preference save(long actor, long sport, Update input) {
        // The same account lock also serializes changes to the parent sport preference.
        if (users.lockUser(actor)==null)
            throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","账号不可用");
        accounts.me(actor);
        requireOwnContext(actor, sport);
        var ids=validate(input);
        var current=preferences.find(actor,sport);
        long version=current==null?0:current.version();
        if (version==Long.MAX_VALUE || version!=input.expectedVersion()) throw changed();

        // Clearing remains possible after removal/disablement. Other saves require a current selection.
        if (input.mode()!=Mode.UNKNOWN) {
            if (!preferences.sportSelected(actor,sport)) throw unavailable();
            var parent=sports.selectionLock(sport);
            if (parent==null || !parent.enabled) throw unavailable();
            for (long id:ids) {
                var position=preferences.selectionLock(sport,id);
                if (position==null || !position.enabled()) throw unavailable();
            }
        }
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (current==null) preferences.insert(actor,sport,input.mode(),now);
        else if (preferences.update(actor,sport,version,input.mode(),now)!=1) throw changed();
        preferences.clear(actor,sport);
        for (long id:ids) preferences.add(actor,sport,id);
        return view(actor,sport);
    }

    private TreeSet<Long> validate(Update input) {
        if (input==null || input.expectedVersion()==null || input.expectedVersion()<0
                || input.mode()==null || input.positionIds()==null || input.positionIds().size()>5) throw invalid();
        var ids=new TreeSet<Long>();
        for (var id:input.positionIds()) {
            try {
                if (id==null || !id.matches("[1-9][0-9]{0,18}") || !ids.add(Long.parseLong(id))) throw invalid();
            } catch (NumberFormatException e) { throw invalid(); }
        }
        if (input.mode()==Mode.SELECTED ? ids.isEmpty() : !ids.isEmpty()) throw invalid();
        return ids;
    }

    private void requireOwnContext(long actor, long sport) {
        // An arbitrary route cannot probe an unselected, never-saved dictionary entry.
        if (preferences.find(actor,sport)==null && !preferences.sportSelected(actor,sport)) throw missing();
    }

    private Preference view(long actor, long sport) {
        var row=preferences.find(actor,sport);
        var parent=sports.find(sport);
        if (parent==null) throw missing();
        var item=new PersonalSportDtos.Sport(parent.id.toString(),parent.code,parent.name,parent.enabled);
        return new Preference(row==null?0:row.version(),row==null?Mode.UNKNOWN:row.mode(),item,
                preferences.sportSelected(actor,sport),row==null?List.of():preferences.choices(actor,sport));
    }
    private static ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND,"SPORT_POSITION_PREFERENCE_NOT_FOUND","本人未选择该项目，也没有已保存的位置意愿"); }
    private static ApiException changed() { return new ApiException(HttpStatus.CONFLICT,"SPORT_POSITION_PREFERENCE_CHANGED","位置意愿已变化，请重新读取核对"); }
    private static ApiException unavailable() { return new ApiException(HttpStatus.CONFLICT,"SPORT_POSITION_UNAVAILABLE","项目未选中或项目/位置已不可用，请重新选择或清空"); }
    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST,"SPORT_POSITION_PREFERENCE_INVALID","请选择未填写、位置均可或1至5个不重复的位置"); }
}
