package com.competitionpartner.modules.auth.config;

import com.competitionpartner.modules.auth.service.AccountPrincipal;
import com.competitionpartner.modules.user.mapper.AccountMapper;
import jakarta.servlet.FilterChain;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Unit-only failure injection. Real lifecycle/session revocation is tested separately with HTTP/MySQL. */
class SessionGuardFilterTest {
    private static final Instant NOW=Instant.parse("2026-11-04T01:00:00Z");
    private AccountMapper accounts;
    private SessionPolicy policy;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;
    private MockHttpSession session;
    private FilterChain chain;

    @BeforeEach void setup() {
        SecurityContextHolder.clearContext();
        accounts=mock(AccountMapper.class);
        when(accounts.sessionState(7L)).thenReturn(new AccountMapper.SessionState("ACTIVE",2,NOW));
        when(accounts.roles(7L)).thenReturn(List.of("USER"));
        policy=new SessionPolicy(Clock.fixed(NOW,ZoneOffset.UTC),"PT8H");
        request=new MockHttpServletRequest("GET","/api/v1/me/security");
        request.setServletPath("/api/v1/me/security");
        request.setAttribute("requestId","unit-security-check");
        session=new MockHttpSession();
        session.setAttribute(SessionPolicy.AUTHENTICATED_AT,NOW.minusSeconds(60).toEpochMilli());
        request.setSession(session);
        response=new MockHttpServletResponse();
        chain=mock(FilterChain.class);
        var principal=new AccountPrincipal(7L,"only-a-unit-fixture",true,2,List.of("USER"));
        principal.eraseCredentials();
        var context=SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities()));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,context);
        new HttpSessionCsrfTokenRepository().saveToken(new DefaultCsrfToken("X-CSRF-TOKEN","_csrf","anonymous-csrf-fixture"),request,response);
        SecurityContextHolder.setContext(context);
    }
    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    @Test void currentVersionAndRolesContinueWithoutLoadingTheCredentialHash() throws Exception {
        new SessionGuardFilter(accounts,policy,false).doFilter(request,response,chain);
        verify(chain).doFilter(request,response);
        verify(accounts).sessionState(7L); verify(accounts).roles(7L);
        verifyNoMoreInteractions(accounts);
        assertFalse(session.isInvalid());
    }

    @Test void staleVersionRemovesAuthenticationButKeepsAnonymousCsrfForControlledRelogin() throws Exception {
        when(accounts.sessionState(7L)).thenReturn(new AccountMapper.SessionState("ACTIVE",3,NOW));
        new SessionGuardFilter(accounts,policy,true).doFilter(request,response,chain);
        assertEquals(401,response.getStatus()); assertAnonymousSession();
        assertTrue(response.getContentAsString().contains("SESSION_REVOKED"));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(chain);
    }

    @Test void changedAuthoritiesCannotUseTheOldSessionSnapshot() throws Exception {
        when(accounts.roles(7L)).thenReturn(List.of("USER","ADMIN"));
        new SessionGuardFilter(accounts,policy,true).doFilter(request,response,chain);
        assertEquals(401,response.getStatus()); assertAnonymousSession();
        verifyNoInteractions(chain);
    }

    @Test void nonLocalModeRejectsAnUnverifiedAccountDespiteAValidCookie() throws Exception {
        when(accounts.sessionState(7L)).thenReturn(new AccountMapper.SessionState("ACTIVE",2,null));
        new SessionGuardFilter(accounts,policy,false).doFilter(request,response,chain);
        assertEquals(401,response.getStatus()); assertAnonymousSession();
        verifyNoInteractions(chain);
    }

    @Test void expiredSessionStopsBeforeQueryingPrivateAccountState() throws Exception {
        session.setAttribute(SessionPolicy.AUTHENTICATED_AT,NOW.minus(Duration.ofHours(8)).toEpochMilli());
        new SessionGuardFilter(accounts,policy,true).doFilter(request,response,chain);
        assertEquals(401,response.getStatus()); assertAnonymousSession();
        assertTrue(response.getContentAsString().contains("SESSION_EXPIRED"));
        verifyNoInteractions(accounts,chain);
    }

    @Test void databaseOutageFailsClosedWithoutDestroyingAnOtherwiseValidSession() throws Exception {
        when(accounts.sessionState(7L)).thenThrow(new DataAccessResourceFailureException("fixture-database-error-do-not-expose"));
        new SessionGuardFilter(accounts,policy,true).doFilter(request,response,chain);
        assertEquals(503,response.getStatus()); assertFalse(session.isInvalid());
        assertTrue(response.getContentAsString().contains("AUTH_SERVICE_UNAVAILABLE"));
        assertFalse(response.getContentAsString().contains("fixture-database-error"));
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
        verifyNoInteractions(chain);
    }

    @Test void publicAuthenticationRoutesCanRecoverWithoutReusingTheOldPrivateIdentity() throws Exception {
        session.setAttribute(SessionPolicy.AUTHENTICATED_AT,NOW.minus(Duration.ofDays(1)).toEpochMilli());
        request.setServletPath("/api/v1/auth/csrf");
        new SessionGuardFilter(accounts,policy,true).doFilter(request,response,chain);
        verify(chain).doFilter(request,response);
        verifyNoInteractions(accounts);
    }
    private void assertAnonymousSession() {
        assertFalse(session.isInvalid());
        assertNull(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));
        assertNull(session.getAttribute(SessionPolicy.AUTHENTICATED_AT));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals("anonymous-csrf-fixture",new HttpSessionCsrfTokenRepository().loadToken(request).getToken());
    }
}
