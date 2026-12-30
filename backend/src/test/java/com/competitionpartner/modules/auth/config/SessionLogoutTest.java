package com.competitionpartner.modules.auth.config;

import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SessionLogoutTest {
    @AfterEach void cleanup() { SecurityContextHolder.clearContext(); }
    @Test void logoutExpiresOnlyConfiguredCookie() {
        var request = new MockHttpServletRequest();
        request.getServletContext().getSessionCookieConfig().setName("CP_CUSTOM");
        var response = new MockHttpServletResponse();
        SessionLogout.logout(request, response);
        assertEquals(0,response.getCookie("CP_CUSTOM").getMaxAge());
        assertNull(response.getCookie("CP_SESSION"));
    }
    @Test void concurrentInvalidationStillClearsThreadIdentityAndCookie() {
        var request=mock(jakarta.servlet.http.HttpServletRequest.class);
        var session=mock(HttpSession.class);
        when(request.getSession(false)).thenReturn(session);
        when(request.getContextPath()).thenReturn("");
        doThrow(new IllegalStateException("already ended by another request")).when(session).invalidate();
        var response=new MockHttpServletResponse();
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated("fixture",null,java.util.List.of()));
        assertDoesNotThrow(()->SessionLogout.logout(request,response));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        assertEquals(0,response.getCookie("CP_SESSION").getMaxAge());
    }
    @Test void explicitLogoutInvalidatesCurrentSessionAndRemovesCookie() {
        var request=new MockHttpServletRequest(); var session=new MockHttpSession();
        request.setSession(session); var response=new MockHttpServletResponse();
        SessionLogout.logout(request,response);
        assertTrue(session.isInvalid()); assertEquals(0,response.getCookie("CP_SESSION").getMaxAge());
    }
}
