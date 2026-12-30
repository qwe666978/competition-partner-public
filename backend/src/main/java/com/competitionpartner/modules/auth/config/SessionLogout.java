package com.competitionpartner.modules.auth.config;

import jakarta.servlet.http.*;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

/** Separate revoked authentication from an anonymous CSRF session used for re-login. */
public final class SessionLogout {
    private SessionLogout() {}
    public static void revokeAuthentication(HttpServletRequest request) {
        clear(request,false);
    }
    public static void logout(HttpServletRequest request,HttpServletResponse response) {
        try { clear(request,true); }
        finally {
            // Cookies are shared across ports. Only expire the session owned by this instance.
            var context = request.getServletContext();
            var name = context == null ? null : context.getSessionCookieConfig().getName();
            new CookieClearingLogoutHandler(name == null ? "CP_SESSION" : name).logout(request,response,null);
        }
    }
    private static void clear(HttpServletRequest request,boolean invalidate) {
        try {
            var session=request.getSession(false);
            if (session!=null) {
                if (invalidate) session.invalidate();
                else {
                    session.removeAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
                    session.removeAttribute(SessionPolicy.AUTHENTICATED_AT);
                }
            }
        } catch (IllegalStateException alreadyInvalidated) {
            // Another request may already have ended this session. Still clear this thread's identity.
        } finally { SecurityContextHolder.clearContext(); }
    }
}
