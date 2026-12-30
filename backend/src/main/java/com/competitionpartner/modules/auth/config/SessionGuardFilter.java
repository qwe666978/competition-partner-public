package com.competitionpartner.modules.auth.config;

import com.competitionpartner.common.ApiErrors;
import com.competitionpartner.modules.auth.service.AccountPrincipal;
import com.competitionpartner.modules.user.mapper.AccountMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/** Registered only inside SecurityFilterChain, after context loading and before CSRF/authorization. */
public class SessionGuardFilter extends OncePerRequestFilter {
    private static final Set<String> PUBLIC_AUTH=Set.of("/api/v1/auth/csrf","/api/v1/auth/login","/api/v1/auth/register","/api/v1/auth/logout",
        "/api/v1/auth/recovery","/api/v1/auth/recovery/reset","/api/v1/auth/recovery/email");
    private final AccountMapper accounts;
    private final SessionPolicy policy;
    private final boolean localMode;
    public SessionGuardFilter(AccountMapper accounts,SessionPolicy policy,boolean localMode) {
        this.accounts=accounts; this.policy=policy; this.localMode=localMode;
    }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        String path=request.getServletPath();
        if ("GET".equals(request.getMethod()) && path.matches("/api/v1/matching-games/[^/]+/platforms/[^/]+/regions")) return true;
        if ("GET".equals(request.getMethod()) && path.matches("/api/v1/matching-games/[^/]+/platforms")) return true;
        if ("GET".equals(request.getMethod()) && path.matches("/api/v1/matching-sports/[^/]+/positions")) return true;
        if ("GET".equals(request.getMethod()) && path.matches("/api/v1/matching-cities/[^/]+/venues")) return true;
        if ("GET".equals(request.getMethod()) && (path.equals("/api/v1/competition-categories") || (path.equals("/api/v1/matching-cities") || path.equals("/api/v1/matching-sports") || path.equals("/api/v1/matching-games")))) return true;
        if ("GET".equals(request.getMethod()) && (path.equals("/api/v1/competitions") || path.matches("/api/v1/competitions/[^/]+"))) return true;
        if ("GET".equals(request.getMethod()) && path.matches("/api/v1/competition-links/[^/]+")) return true;
        return !path.startsWith("/api/v1/") || PUBLIC_AUTH.contains(path);
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException, IOException {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        if (authentication==null || !authentication.isAuthenticated()) { chain.doFilter(request,response); return; }
        if (!(authentication.getPrincipal() instanceof AccountPrincipal principal) || policy.expired(request.getSession(false))) {
            reject(request,response,"SESSION_EXPIRED","登录已过期，请重新登录"); return;
        }
        try {
            var state=accounts.sessionState(Long.parseLong(principal.getUsername()));
            var currentRoles=accounts.roles(Long.parseLong(principal.getUsername())).stream().map(role -> "ROLE_"+role).collect(Collectors.toSet());
            var sessionRoles=principal.getAuthorities().stream().map(role -> role.getAuthority()).collect(Collectors.toSet());
            if (state==null || !"ACTIVE".equals(state.status()) || (!localMode && state.emailVerifiedAt()==null)
                || state.securityVersion()!=principal.getSecurityVersion() || !currentRoles.equals(sessionRoles)) {
                reject(request,response,"SESSION_REVOKED","登录状态已变化，请重新登录"); return;
            }
        } catch (DataAccessException e) {
            // Fail closed without exposing SQL or destroying an otherwise valid session on an outage.
            ApiErrors.write(request,response,503,"AUTH_SERVICE_UNAVAILABLE","暂时无法确认登录状态，请稍后重试"); return;
        }
        chain.doFilter(request,response);
    }
    private static void reject(HttpServletRequest request,HttpServletResponse response,String code,String message) throws IOException {
        SessionLogout.revokeAuthentication(request);
        ApiErrors.write(request,response,401,code,message);
    }
}
