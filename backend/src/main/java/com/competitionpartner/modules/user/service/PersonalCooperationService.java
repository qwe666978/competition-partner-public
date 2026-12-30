package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.PersonalCooperationDtos.*;
import com.competitionpartner.modules.user.mapper.PersonalCooperationMapper;
import com.competitionpartner.modules.user.mapper.PersonalCooperationMapper.Stored;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PersonalCooperationService {
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final PersonalCooperationMapper preferences;
    private final Clock clock;
    public PersonalCooperationService(AccountService accounts,UserBlockMapper users,PersonalCooperationMapper preferences,Clock clock){
        this.accounts=accounts;this.users=users;this.preferences=preferences;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Preference read(long actor){accounts.me(actor);return response(preferences.read(actor));}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Preference update(long actor,Update input){
        accounts.me(actor);
        var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        validate(input);
        if(input.useForMatching() && !"ADULT".equals(user.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前版本仅成年人可开启此项授权，仍可关闭现有授权");
        var before=preferences.read(actor);long version=before==null?0:before.version();
        if(version==Long.MAX_VALUE || version!=input.expectedVersion())throw changed();
        var next=new Stored(version+1,input.mode(),input.useForMatching(),input.displaySummary());
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(before==null)preferences.insert(actor,next,now);
        else if(preferences.update(actor,version,next,now)!=1)throw changed();
        preferences.event(actor,next,(before==null?Mode.UNKNOWN:before.mode())!=input.mode(),now);
        return response(next);
    }
    public static void validate(Update input){
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<0 || input.mode()==null || input.useForMatching()==null || input.displaySummary()==null)
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请完整提交版本、个人合作方式和两个明确授权开关");
        if(input.displaySummary() && !input.useForMatching())throw new ApiException(HttpStatus.BAD_REQUEST,"COOPERATION_DISPLAY_REQUIRES_USE","展示摘要必须同时允许匹配使用，撤销使用时请同时撤销展示");
    }
    private static Preference response(Stored s){return s==null?new Preference(0,Mode.UNKNOWN,false,false):new Preference(s.version(),s.mode(),s.useForMatching(),s.displaySummary());}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"PERSONAL_COOPERATION_CHANGED","个人合作方式已变化，请重新读取本人设置");}
}
