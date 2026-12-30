package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.GamePlatformConsentDtos.*;
import com.competitionpartner.modules.user.mapper.*;
import java.time.Clock;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class GamePlatformConsentService {
    private final GamePlatformConsentMapper consents;
    private final UserBlockMapper users;
    private final AccountService accounts;
    private final Clock clock;

    public GamePlatformConsentService(GamePlatformConsentMapper consents, UserBlockMapper users, AccountService accounts, Clock clock) {
        this.consents=consents; this.users=users; this.accounts=accounts; this.clock=clock;
    }

    @Transactional(readOnly=true)
    public Consent read(long actor) {
        accounts.me(actor);
        var saved=consents.find(actor);
        return saved==null ? new Consent(0,false) : saved;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Consent save(long actor, Update input) {
        // All first inserts and later changes serialize on the existing account row.
        var account=users.lockUser(actor);
        if(account==null) throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","账号不可用");
        accounts.me(actor);
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<0 || input.useForMatching()==null)
            throw new ApiException(HttpStatus.BAD_REQUEST,"GAME_PLATFORM_CONSENT_INVALID","请核对游戏平台意愿使用授权");
        if(input.useForMatching() && !"ADULT".equals(account.ageBand()))
            throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","仅有效成年账号可开启授权");
        var old=consents.find(actor);
        long version=old==null ? 0 : old.version();
        if(version==Long.MAX_VALUE || version!=input.expectedVersion()) throw changed();
        if(old==null) consents.insert(actor,input.useForMatching(),clock.instant());
        else if(consents.update(actor,version,input.useForMatching(),clock.instant())!=1) throw changed();
        return new Consent(version+1,input.useForMatching());
    }

    private static ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT,"GAME_PLATFORM_CONSENT_CHANGED","游戏平台意愿授权已变化，请重新读取");
    }
}
