package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.MatchingConsentDtos.*;
import com.competitionpartner.modules.user.mapper.MatchingConsentMapper;
import com.competitionpartner.modules.user.mapper.MatchingConsentMapper.Stored;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class MatchingConsentService {
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final MatchingConsentMapper consents;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    public MatchingConsentService(AccountService accounts,UserBlockMapper users,MatchingConsentMapper consents,Clock clock) {
        this.accounts=accounts;this.users=users;this.consents=consents;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Consent read(long actor) {accounts.me(actor);return response(consents.read(actor));}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Consent update(long actor,Update input) {
        accounts.me(actor);
        // This existing user-row lock also serializes first creation, age/status changes and later updates.
        var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        var use=selection(input.useFields());var display=selection(input.displayFields());
        if(!use.containsAll(display))throw new ApiException(HttpStatus.BAD_REQUEST,"CONSENT_DISPLAY_REQUIRES_USE","展示授权必须同时允许匹配使用，请一并调整后保存");
        if(!use.isEmpty() && !"ADULT".equals(user.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前版本仅成年人可开启匹配资料授权，仍可关闭现有授权");
        var before=consents.read(actor);long version=before==null?0:before.version();
        if(input.expectedVersion()==null || input.expectedVersion()<0)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供有效授权版本");
        if(version==Long.MAX_VALUE || input.expectedVersion()!=version)throw new ApiException(HttpStatus.CONFLICT,"MATCH_CONSENT_CHANGED","匹配授权已变化，请重新读取本人设置");
        var stored=new Stored(version+1,use.contains(Field.SKILLS),use.contains(Field.COMMON_TIME),use.contains(Field.GOALS),use.contains(Field.PREFERENCES),
            display.contains(Field.SKILLS),display.contains(Field.COMMON_TIME),display.contains(Field.GOALS),display.contains(Field.PREFERENCES));
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(before==null)consents.insert(actor,stored,now);
        else if(consents.update(actor,version,stored,now)!=1)throw new ApiException(HttpStatus.CONFLICT,"MATCH_CONSENT_CHANGED","匹配授权已变化，请重新读取本人设置");
        var result=response(stored);
        consents.event(actor,result.version(),json.writeValueAsString(result),now);
        return result;
    }
    private static EnumSet<Field> selection(List<Field> fields) {
        if(fields==null || fields.size()>4 || fields.stream().anyMatch(Objects::isNull))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请完整提交四类授权选择");
        var result=EnumSet.noneOf(Field.class);
        for(var field:fields)if(!result.add(field))throw new ApiException(HttpStatus.BAD_REQUEST,"CONSENT_DUPLICATE_FIELD","同一授权字段不能重复");
        return result;
    }
    private static Consent response(Stored stored) {
        if(stored==null)return new Consent(0,List.of(),List.of());
        var use=new ArrayList<Field>();var display=new ArrayList<Field>();
        if(stored.useSkills())use.add(Field.SKILLS);if(stored.useCommonTime())use.add(Field.COMMON_TIME);
        if(stored.useGoals())use.add(Field.GOALS);if(stored.usePreferences())use.add(Field.PREFERENCES);
        if(stored.displaySkills())display.add(Field.SKILLS);if(stored.displayCommonTime())display.add(Field.COMMON_TIME);
        if(stored.displayGoals())display.add(Field.GOALS);if(stored.displayPreferences())display.add(Field.PREFERENCES);
        return new Consent(stored.version(),use,display);
    }
}
