package com.competitionpartner.modules.auth.config;

import com.competitionpartner.common.ApiException;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SessionPolicyTest {
    private static final Instant NOW=Instant.parse("2026-11-04T10:00:00Z");
    private final SessionPolicy policy=new SessionPolicy(Clock.fixed(NOW,ZoneOffset.UTC),"PT8H");
    @Test void absentAndInvalidatedSessionAreExpired() {
        assertTrue(policy.expired(null));
        var session=new MockHttpSession();
        assertTrue(policy.expired(session));
        session.invalidate();
        assertTrue(policy.expired(session));
        assertThrows(ApiException.class,()->policy.info(session));
        assertThrows(ApiException.class,()->policy.info(null));
    }
    @Test void invalidOrFutureTimestampCannotExtendAuthentication() {
        var session=new MockHttpSession();
        session.setAttribute(SessionPolicy.AUTHENTICATED_AT,"not-a-timestamp");
        assertTrue(policy.expired(session));
        session.setAttribute(SessionPolicy.AUTHENTICATED_AT,NOW.plusMillis(1).toEpochMilli());
        assertTrue(policy.expired(session));
    }
    @Test void exactAbsoluteBoundaryExpiresButOneMillisecondBeforeDoesNot() {
        var session=new MockHttpSession();
        session.setAttribute(SessionPolicy.AUTHENTICATED_AT,NOW.minus(Duration.ofHours(8)).plusMillis(1).toEpochMilli());
        assertFalse(policy.expired(session));
        session.setAttribute(SessionPolicy.AUTHENTICATED_AT,NOW.minus(Duration.ofHours(8)).toEpochMilli());
        assertTrue(policy.expired(session));
    }
    @Test void loginTimeIsAuthenticationTimeRatherThanAnonymousSessionCreation() {
        var request=new MockHttpServletRequest();
        policy.recordLogin(request);
        assertEquals(NOW,policy.info(request.getSession()).sessionStartedAt());
        assertEquals(NOW.plus(Duration.ofHours(8)),policy.info(request.getSession()).absoluteExpiresAt());
    }
    @Test void nonpositiveMaxAgeCannotStartApplication() {
        assertThrows(IllegalArgumentException.class,()->new SessionPolicy(Clock.systemUTC(),"PT0S"));
        assertThrows(IllegalArgumentException.class,()->new SessionPolicy(Clock.systemUTC(),"PT-1H"));
    }
    @Test void infoUsesOneSnapshotWhenAnotherRequestClearsTheTimestamp() {
        var session=mock(jakarta.servlet.http.HttpSession.class);
        when(session.getAttribute(SessionPolicy.AUTHENTICATED_AT)).thenReturn(NOW.toEpochMilli(),(Object)null);
        assertEquals(NOW,policy.info(session).sessionStartedAt());
        verify(session,times(1)).getAttribute(SessionPolicy.AUTHENTICATED_AT);
        assertThrows(ApiException.class,()->policy.info(session));
    }
}
