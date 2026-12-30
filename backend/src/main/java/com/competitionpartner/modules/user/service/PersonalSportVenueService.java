package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.mapper.CityCatalogMapper;

import com.competitionpartner.modules.user.dto.PersonalSportVenueDtos.*;
import com.competitionpartner.modules.user.mapper.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PersonalSportVenueService {
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final PersonalSportVenueMapper preferences;
    private final CityCatalogMapper cities;
    private final Clock clock;

    public PersonalSportVenueService(AccountService accounts, UserBlockMapper users,
            PersonalSportVenueMapper preferences, CityCatalogMapper cities, Clock clock) {
        this.accounts=accounts; this.users=users; this.preferences=preferences; this.cities=cities; this.clock=clock;
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor, int page) {
        accounts.me(actor);
        if (page<1) throw invalid();
        return new Page(preferences.contexts(actor,((long)page-1)*20).stream()
                .map(city->view(actor,city)).toList(),page,20,preferences.contextCount(actor));
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Preference read(long actor, long city) {
        accounts.me(actor);
        requireOwnContext(actor, city);
        return view(actor, city);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Preference save(long actor, long city, Update input) {
        // Serialize this user's per-city versions without changing other private preferences.
        if (users.lockUser(actor)==null)
            throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","账号不可用");
        accounts.me(actor);
        var ids=validate(input);
        var parent=cities.selectionLock(city);
        var current=preferences.find(actor,city);
        if(parent==null || (current==null && !parent.enabled))throw missing();
        long version=current==null?0:current.version();
        if (version==Long.MAX_VALUE || version!=input.expectedVersion()) throw changed();

        // Existing disabled contexts remain readable and clearable. Other saves need enabled dictionary items.
        if (input.mode()!=Mode.UNKNOWN) {
            if (!parent.enabled) throw unavailable();
            for (long id:ids) {
                var venue=preferences.selectionLock(city,id);
                if (venue==null || !venue.enabled()) throw unavailable();
            }
        }
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if (current==null) preferences.insert(actor,city,input.mode(),now);
        else if (preferences.update(actor,city,version,input.mode(),now)!=1) throw changed();
        preferences.clear(actor,city);
        for (long id:ids) preferences.add(actor,city,id);
        return view(actor,city);
    }

    private TreeSet<Long> validate(Update input) {
        if (input==null || input.expectedVersion()==null || input.expectedVersion()<0
                || input.mode()==null || input.venueIds()==null || input.venueIds().size()>5) throw invalid();
        var ids=new TreeSet<Long>();
        for (var id:input.venueIds()) {
            try {
                if (id==null || !id.matches("[1-9][0-9]{0,18}") || !ids.add(Long.parseLong(id))) throw invalid();
            } catch (NumberFormatException e) { throw invalid(); }
        }
        if (input.mode()==Mode.SELECTED ? ids.isEmpty() : !ids.isEmpty()) throw invalid();
        return ids;
    }

    private void requireOwnContext(long actor, long city) {
        var parent=cities.find(city);
        if(parent==null || (preferences.find(actor,city)==null && !parent.enabled))throw missing();
    }
    private Preference view(long actor, long city) {
        var row=preferences.find(actor,city);
        var parent=cities.find(city);
        if(parent==null)throw missing();
        var item=new City(parent.id.toString(),parent.regionName,parent.cityName,parent.enabled);
        return new Preference(row==null?0:row.version(),row==null?Mode.UNKNOWN:row.mode(),item,row==null?List.of():preferences.choices(actor,city));
    }
    private static ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND,"SPORT_VENUE_PREFERENCE_NOT_FOUND","未找到可访问城市或本人场地记录"); }
    private static ApiException changed() { return new ApiException(HttpStatus.CONFLICT,"SPORT_VENUE_PREFERENCE_CHANGED","场地意愿已变化，请重新读取核对"); }
    private static ApiException unavailable() { return new ApiException(HttpStatus.CONFLICT,"SPORT_VENUE_UNAVAILABLE","城市或场地已不可用，请重新选择或清空"); }
    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST,"SPORT_VENUE_PREFERENCE_INVALID","请选择未填写、暂无可达场地或1至5个不重复的场地"); }
}
