package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.DiscoverySettingsDtos.*;
import com.competitionpartner.modules.user.mapper.DiscoverySettingsMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class DiscoverySettingsService {
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final DiscoverySettingsMapper settings;
    private final Clock clock;
    public DiscoverySettingsService(AccountService accounts,UserBlockMapper users,DiscoverySettingsMapper settings,Clock clock) {
        this.accounts=accounts;this.users=users;this.settings=settings;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Settings read(long actor) {accounts.me(actor);return settings.read(actor);}

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Settings update(long actor,Update input) {
        accounts.me(actor);
        // Serialize settings writes with status/age changes, using the same user lock as other privacy settings.
        var owner=users.lockUser(actor);
        if(owner==null || !"ACTIVE".equals(owner.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(input.expectedVersion()==null || input.expectedVersion()<0 || input.enabled()==null)
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请完整提供发现设置和有效版本");
        if(input.enabled() && !"ADULT".equals(owner.ageBand()))
            throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前版本仅成年人可开启被发现，仍可关闭现有设置");
        var before=settings.read(actor);
        if(before==null || before.version()==Long.MAX_VALUE || before.version()!=input.expectedVersion())throw changed();
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(settings.update(actor,before.version(),input.enabled(),now)!=1)throw changed();
        var after=new Settings(input.enabled(),before.version()+1);
        settings.event(actor,after.version(),after.enabled(),now);
        return after;
    }
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"DISCOVERY_SETTINGS_CHANGED","发现设置已变化，请重新读取本人设置");}
}
