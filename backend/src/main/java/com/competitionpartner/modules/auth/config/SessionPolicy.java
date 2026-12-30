package com.competitionpartner.modules.auth.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import com.competitionpartner.common.ApiException;
import org.springframework.http.HttpStatus;

@Component
public class SessionPolicy {
    public static final String AUTHENTICATED_AT="CP_AUTHENTICATED_AT";
    private final Clock clock;
    private final long maxAgeMillis;
    public SessionPolicy(Clock clock,@Value("${app.session.max-age:PT8H}") String maxAge) {
        this.clock=clock;
        this.maxAgeMillis=Duration.parse(maxAge).toMillis();
        if (maxAgeMillis<=0) throw new IllegalArgumentException("Session max age must be positive");
    }
    public void recordLogin(HttpServletRequest request) {
        request.getSession(true).setAttribute(AUTHENTICATED_AT,clock.millis());
    }
    public boolean expired(HttpSession session) {
        return expiredAt(startedAt(session));
    }
    private Long startedAt(HttpSession session) {
        try {
            return session!=null && session.getAttribute(AUTHENTICATED_AT) instanceof Long started?started:null;
        } catch (IllegalStateException e) { return null; }
    }
    private boolean expiredAt(Long started) {
        long now=clock.millis();
        return started==null || started<0 || started>now || now-started>=maxAgeMillis;
    }
    public record SessionInfo(Instant sessionStartedAt,Instant absoluteExpiresAt) {}
    public SessionInfo info(HttpSession session) {
        Long started=startedAt(session);
        if (expiredAt(started)) throw new ApiException(HttpStatus.UNAUTHORIZED,"SESSION_EXPIRED","登录已过期，请重新登录");
        return new SessionInfo(Instant.ofEpochMilli(started),Instant.ofEpochMilli(Math.addExact(started,maxAgeMillis)));
    }
}
