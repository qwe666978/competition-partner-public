package com.competitionpartner.modules.auth.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.domain.AccountRow;
import com.competitionpartner.modules.user.mapper.AccountMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import com.competitionpartner.modules.auth.mapper.RecoveryMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountSecurityService {
    private final AccountMapper mapper;
    private final AccountService accounts;
    private final PasswordEncoder encoder;
    private final RecoveryMapper recovery;
    private final Clock clock;
    public AccountSecurityService(AccountMapper mapper,AccountService accounts,PasswordEncoder encoder,RecoveryMapper recovery,Clock clock) {
        this.recovery=recovery; this.clock=clock;
        this.mapper=mapper; this.accounts=accounts; this.encoder=encoder;
    }
    @Transactional
    public void changePassword(AccountPrincipal principal,String currentPassword,String newPassword) {
        long id=Long.parseLong(principal.getUsername());
        var account=confirmLocked(principal,currentPassword);
        PasswordPolicy.validate(newPassword);
        if (encoder.matches(newPassword,account.getPasswordHash()))
            throw new ApiException(HttpStatus.BAD_REQUEST,"SAME_PASSWORD","新密码不能与当前密码相同");
        if (mapper.changePassword(id,principal.getSecurityVersion(),encoder.encode(newPassword))!=1) conflict();
        recovery.cancelPending(id,clock.instant());
    }
    @Transactional
    public void revokeSessions(AccountPrincipal principal,String currentPassword) {
        long id=confirmLocked(principal,currentPassword).getId();
        if (mapper.revokeSessions(id,principal.getSecurityVersion())!=1) conflict();
        recovery.cancelPending(id,clock.instant());
    }
    /** 调用者的事务内先锁定用户，之后再处理恢复码或申请，避免旧密码并发确认。 */
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
    public AccountRow confirmLocked(AccountPrincipal principal,String currentPassword) {
        long id=Long.parseLong(principal.getUsername());
        var account=recovery.lock(id);
        if(account==null || !"ACTIVE".equals(account.getStatus())) conflict();
        accounts.me(id);
        if (account.getSecurityVersion()!=principal.getSecurityVersion()) conflict();
        if (currentPassword.getBytes(StandardCharsets.UTF_8).length>72 || !encoder.matches(currentPassword,account.getPasswordHash()))
            throw new ApiException(HttpStatus.BAD_REQUEST,"CURRENT_PASSWORD_INVALID","当前密码不正确");
        return account;
    }
    private static void conflict() { throw new ApiException(HttpStatus.CONFLICT,"SECURITY_STATE_CHANGED","账号安全状态已变化，请重新登录"); }
}
