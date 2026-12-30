package com.competitionpartner.modules.auth.service;

import com.competitionpartner.modules.user.mapper.AccountMapper;
import com.competitionpartner.modules.user.service.AccountService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.*;
import org.springframework.stereotype.Service;

@Service
public class AccountUserDetailsService implements UserDetailsService {
    private final AccountMapper accounts;
    private final boolean localMode;
    public AccountUserDetailsService(AccountMapper accounts,@Value("${app.local-account-mode:false}") boolean localMode) {
        this.accounts=accounts; this.localMode=localMode;
    }
    @Override public UserDetails loadUserByUsername(String email) {
        var account=accounts.findByEmail(AccountService.normalizeEmail(email));
        if (account==null) throw new UsernameNotFoundException("Account unavailable");
        return new AccountPrincipal(account.getId(),account.getPasswordHash(),
            "ACTIVE".equals(account.getStatus()) && (localMode || account.getEmailVerifiedAt()!=null),
            account.getSecurityVersion(),accounts.roles(account.getId()));
    }
}
