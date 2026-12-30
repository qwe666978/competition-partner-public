package com.competitionpartner.modules.auth.service;

import java.util.List;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;

/** Server-owned identity snapshot. User erases its password after authentication. */
public final class AccountPrincipal extends User {
    private static final long serialVersionUID=1L;
    private final long securityVersion;
    public AccountPrincipal(long userId,String passwordHash,boolean enabled,long securityVersion,List<String> roles) {
        super(Long.toString(userId),passwordHash,enabled,true,true,true,
            roles.stream().map(role -> new SimpleGrantedAuthority("ROLE_"+role)).toList());
        this.securityVersion=securityVersion;
    }
    public long getSecurityVersion() { return securityVersion; }
}
