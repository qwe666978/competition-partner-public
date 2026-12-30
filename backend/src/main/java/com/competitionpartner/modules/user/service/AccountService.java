package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.auth.dto.RegisterRequest;
import com.competitionpartner.modules.auth.service.PasswordPolicy;
import com.competitionpartner.modules.user.domain.AccountRow;
import com.competitionpartner.modules.user.dto.MeResponse;
import com.competitionpartner.modules.user.dto.ProfileUpdate;
import com.competitionpartner.modules.user.mapper.AccountMapper;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {
    private final AccountMapper mapper;
    private final PasswordEncoder encoder;
    private final boolean localMode;
    public AccountService(AccountMapper mapper, PasswordEncoder encoder, @Value("${app.local-account-mode:false}") boolean localMode) {
        this.mapper=mapper; this.encoder=encoder; this.localMode=localMode;
    }
    @Transactional
    public MeResponse register(RegisterRequest request) {
        if (!localMode) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"REGISTRATION_CLOSED","注册暂未开放");
        if (!"ADULT".equals(request.ageBand())) throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","本地验证版本暂不开放未成年人注册");
        PasswordPolicy.validate(request.password());
        AccountRow account = new AccountRow();
        account.setEmailNormalized(normalizeEmail(request.email()));
        account.setPasswordHash(encoder.encode(request.password()));
        account.setAgeBand("ADULT");
        try { mapper.insert(account); }
        catch (DuplicateKeyException e) { throw new ApiException(HttpStatus.CONFLICT,"REGISTRATION_UNAVAILABLE","无法使用这些信息注册，请尝试登录或联系支持"); }
        mapper.insertProfile(account.getId(), request.nickname().strip());
        mapper.insertUserRole(account.getId());
        mapper.insertMatchPreferences(account.getId());
        return me(account.getId());
    }
    public MeResponse me(long id) {
        AccountRow account=mapper.findById(id);
        if (account==null || !"ACTIVE".equals(account.getStatus()) || (!localMode && account.getEmailVerifiedAt()==null))
            throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效，请重新登录");
        return mapper.profile(id).response(mapper.roles(id));
    }
    @Transactional
    public MeResponse update(long id, ProfileUpdate request) {
        me(id); // Re-check account status on every profile write, including an existing session.
        if (request.nickname().strip().isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","昵称不能为空");
        ProfileUpdate clean = new ProfileUpdate(request.nickname().strip(),optional(request.school()),optional(request.major()),
            optional(request.cityCode()),optional(request.bio()),optional(request.background()),request.expectedVersion());
        if (mapper.updateProfile(id,clean)!=1) throw new ApiException(HttpStatus.CONFLICT,"PROFILE_VERSION_CONFLICT","资料已更新，请刷新后重新编辑");
        return me(id);
    }
    public static String normalizeEmail(String email) { return email.strip().toLowerCase(Locale.ROOT); }
    private static String optional(String value) { return value==null || value.isBlank()?null:value.strip(); }
}
