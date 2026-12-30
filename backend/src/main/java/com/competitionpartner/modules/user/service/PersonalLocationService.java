package com.competitionpartner.modules.user.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.PersonalLocationDtos.*;
import com.competitionpartner.modules.user.mapper.PersonalLocationMapper;
import com.competitionpartner.modules.user.mapper.PersonalLocationMapper.Stored;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.matching.service.MatchingCityAccess;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PersonalLocationService {
    private final AccountService accounts;private final UserBlockMapper users;private final PersonalLocationMapper preferences;private final MatchingCityAccess cities;private final Clock clock;
    public PersonalLocationService(AccountService accounts,UserBlockMapper users,PersonalLocationMapper preferences,MatchingCityAccess cities,Clock clock){this.accounts=accounts;this.users=users;this.preferences=preferences;this.cities=cities;this.clock=clock;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Preference read(long actor){accounts.me(actor);return response(actor,preferences.read(actor));}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Preference update(long actor,Update input){
        accounts.me(actor);var user=users.lockUser(actor);if(user==null || !"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        var body=normalize(input);if(body.useForMatching() && !"ADULT".equals(user.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前仅成年账号可开启城市授权，仍可关闭现有授权");
        var before=preferences.read(actor);long version=before==null?0:before.version();if(version==Long.MAX_VALUE || version!=body.expectedVersion())throw new ApiException(HttpStatus.CONFLICT,"PERSONAL_LOCATION_CHANGED","个人城市已变化，请重新读取");
        var oldIds=preferences.cities(actor);var ids=body.cityIds().stream().map(Long::parseLong).toList();
        boolean changed=(before==null?Mode.UNKNOWN:before.mode())!=body.mode() || !oldIds.equals(ids);
        boolean reduced=before!=null && !changed && (!body.useForMatching() || before.useForMatching()) && (!body.displaySummary() || before.displaySummary()) && (before.useForMatching() && !body.useForMatching() || before.displaySummary() && !body.displaySummary());
        if(!reduced)for(long id:ids){var c=cities.lockForSelection(id);if(c==null || !c.enabled())throw new ApiException(HttpStatus.CONFLICT,"LOCATION_CITY_UNAVAILABLE","城市已停用或不可用，请改选启用项；仍可保持原清单关闭授权");}
        var next=new Stored(version+1,body.mode(),body.useForMatching(),body.displaySummary());var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(before==null)preferences.insert(actor,next,now);else if(preferences.update(actor,version,next,now)!=1)throw new ApiException(HttpStatus.CONFLICT,"PERSONAL_LOCATION_CHANGED","个人城市版本已变化");
        if(changed){preferences.clearCities(actor);int slot=0;for(long id:ids)preferences.city(actor,id,++slot);}
        preferences.event(actor,next,changed,now);return response(actor,next);
    }
    public static Update normalize(Update input){
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<0 || input.mode()==null || input.cityIds()==null || input.cityIds().size()>5 || input.useForMatching()==null || input.displaySummary()==null)throw invalid();
        var ids=new TreeSet<Long>();for(var id:input.cityIds()){try{if(id==null || !id.matches("[1-9][0-9]{0,18}") || !ids.add(Long.parseLong(id)))throw invalid();}catch(NumberFormatException e){throw invalid();}}
        if((input.mode()==Mode.SELECTED_CITIES)!=!ids.isEmpty())throw invalid();
        if(input.displaySummary() && !input.useForMatching())throw new ApiException(HttpStatus.BAD_REQUEST,"LOCATION_DISPLAY_REQUIRES_USE","展示摘要须同时允许匹配使用，撤销使用时请同时撤销展示");
        return new Update(input.expectedVersion(),input.mode(),ids.stream().map(Object::toString).toList(),input.useForMatching(),input.displaySummary());
    }
    private Preference response(long actor,Stored s){
        var selected=new ArrayList<City>();var unavailable=new ArrayList<String>();for(long id:preferences.cities(actor)){var c=cities.read(id);if(c==null)throw new IllegalStateException("Missing referenced city");selected.add(new City(Long.toString(id),c.regionName(),c.cityName()));if(!c.enabled())unavailable.add(Long.toString(id));}
        return s==null?new Preference(0,Mode.UNKNOWN,List.of(),List.of(),false,false):new Preference(s.version(),s.mode(),List.copyOf(selected),List.copyOf(unavailable),s.useForMatching(),s.displaySummary());
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"PERSONAL_LOCATION_INVALID","请完整提供版本、三态、1至5个限定城市或空清单、两个明确授权开关");}
}
