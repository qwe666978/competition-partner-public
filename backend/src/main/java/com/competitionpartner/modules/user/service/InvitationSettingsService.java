package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.InvitationSettingsDtos.*;
import com.competitionpartner.modules.user.mapper.InvitationSettingsMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class InvitationSettingsService {
    private final AccountService accounts;
    private final InvitationSettingsMapper settings;
    private final UserBlockMapper users;
    public InvitationSettingsService(AccountService accounts,InvitationSettingsMapper settings,UserBlockMapper users) {
        this.accounts=accounts;this.settings=settings;this.users=users;
    }
    @Transactional(readOnly=true)
    public Settings read(long actor) {accounts.me(actor);return settings.read(actor);}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Settings update(long actor,Update input) {
        accounts.me(actor);
        var owner=users.lockUser(actor);
        if(owner==null || !"ACTIVE".equals(owner.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(Boolean.TRUE.equals(input.enabled()) && !"ADULT".equals(owner.ageBand()))
            throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前版本尚未开放未成年人接收邀请");
        if(input.expectedVersion()==Long.MAX_VALUE || settings.update(actor,input.expectedVersion(),input.enabled())!=1)
            throw new ApiException(HttpStatus.CONFLICT,"INVITATION_SETTINGS_CHANGED","邀请设置已变化，请重读本人设置");
        return settings.read(actor);
    }
}
