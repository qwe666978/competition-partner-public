package com.competitionpartner.modules.auth.config;

import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;

class AuthSafetyTest {
    @Test void moderationAndPublicConsentKeepSharedWriteLimitWithoutBlockingReads() throws Exception {
        var clock = Clock.fixed(Instant.parse("2026-12-27T00:00:00Z"), ZoneOffset.UTC);
        var limiter = new AuthRateLimitFilter(2, 3, clock);
        String[] routes = {"/me/reports", "/admin/review-rechecks/1/claim",
            "/me/review-followups/1/notes", "/me/teams/1/reviews/2/summary-consent", "/me/review-summary"};
        // 同一分钟，来自同一地址的不同业务操作也必须累计。第 31 次写入被拒绝。
        for (int i = 0; i < 30; i++) {
            assertEquals(204, through(limiter, i % 5 < 3 ? "POST" : "PUT", routes[i % 5]).getStatus());
        }
        var denied = through(limiter, "PUT", "/me/review-summary");
        assertEquals(429, denied.getStatus());
        assertEquals("60", denied.getHeader("Retry-After"));
        assertEquals(204, through(limiter, "GET", "/me/review-summary").getStatus());
    }

    private MockHttpServletResponse through(AuthRateLimitFilter limiter, String method, String route) throws Exception {
        var request = new MockHttpServletRequest(method, "/api/v1" + route);
        request.setServletPath(request.getRequestURI());
        request.setRemoteAddr("192.0.2.18");
        var response = new MockHttpServletResponse();
        limiter.doFilter(request, response, (req, res) -> ((jakarta.servlet.http.HttpServletResponse) res).setStatus(204));
        return response;
    }

    @Test void automaticReminderChecksCannotUseUpRevocationQuota()throws Exception{
        var limiter=new AuthRateLimitFilter(2,3,Clock.fixed(Instant.parse("2026-12-27T00:00:00Z"),ZoneOffset.UTC));
        for(String method:new String[]{"POST","PUT","GET"}){
            String path="/api/v1/me/reminders"+("POST".equals(method)?"/check":"");
            int limit="GET".equals(method)?60:20;
            for(int i=0;i<=limit;i++){
                var req=new MockHttpServletRequest(method,path);req.setServletPath(path);req.setRemoteAddr("192.0.2.17");
                var res=new MockHttpServletResponse();
                limiter.doFilter(req,res,(a,b)->((jakarta.servlet.http.HttpServletResponse)b).setStatus(204));
                assertEquals(i<limit?204:429,res.getStatus());
                if(i==limit)assertEquals("60",res.getHeader("Retry-After"));
            }
        }
    }
    @Test void candidatesAndSinglePreviewShareDefaultThirtyReadQuota()throws Exception{
        var limiter=new AuthRateLimitFilter(2,3,Clock.fixed(Instant.parse("2026-12-03T00:00:00Z"),ZoneOffset.UTC));
        for(int i=0;i<31;i++){
            String path=i%2==0?"/api/v1/me/matches/positions":"/api/v1/me/matches/teams/1/positions/DEV";
            var req=new MockHttpServletRequest("GET",path);req.setServletPath(path);req.setRemoteAddr("192.0.2.9");
            var res=new MockHttpServletResponse();limiter.doFilter(req,res,(a,b)->((jakarta.servlet.http.HttpServletResponse)b).setStatus(204));
            assertEquals(i<30?204:429,res.getStatus());if(i==30)assertEquals("60",res.getHeader("Retry-After"));
        }
    }
    @Test void blockWritesShareQuotaAcrossTargetsAndMethodsButReadsRemainAvailable() throws Exception {
        var limiter=new AuthRateLimitFilter(2,3,Clock.fixed(Instant.parse("2026-11-12T00:00:00Z"),ZoneOffset.UTC));
        for(int i=0;i<6;i++){
            var request=new MockHttpServletRequest(i%2==0?"PUT":"DELETE","/api/v1/me/blocks/"+(i+1));
            request.setServletPath(request.getRequestURI());request.setRemoteAddr("192.0.2.1");
            request.addHeader("X-Forwarded-For","203.0.113."+i);
            var response=new MockHttpServletResponse();
            limiter.doFilter(request,response,(req,res)->((jakarta.servlet.http.HttpServletResponse)res).setStatus(204));
            if(i<5)assertEquals(204,response.getStatus());else{assertEquals(429,response.getStatus());assertEquals("60",response.getHeader("Retry-After"));}
        }
        var read=new MockHttpServletRequest("GET","/api/v1/me/blocks");read.setServletPath(read.getRequestURI());read.setRemoteAddr("192.0.2.1");
        var response=new MockHttpServletResponse();limiter.doFilter(read,response,(req,res)->((jakarta.servlet.http.HttpServletResponse)res).setStatus(204));
        assertEquals(204,response.getStatus());
        var other=new MockHttpServletRequest("PUT","/api/v1/me/blocks/7");other.setServletPath(other.getRequestURI());other.setRemoteAddr("192.0.2.2");
        response=new MockHttpServletResponse();limiter.doFilter(other,response,(req,res)->((jakarta.servlet.http.HttpServletResponse)res).setStatus(204));assertEquals(204,response.getStatus());
    }
    @Test void limiterStopsRepeatedAttempts() {
        var limiter=new AuthRateLimitFilter(2,3,Clock.fixed(Instant.parse("2026-11-04T00:00:00Z"),ZoneOffset.UTC));
        assertTrue(limiter.allow("client",2)); assertTrue(limiter.allow("client",2));
        assertFalse(limiter.allow("client",2)); assertTrue(limiter.allow("another-client",2));
    }
    @Test void limiterExpiresWindow() {
        class MutableClock extends Clock {
            Instant now=Instant.parse("2026-11-04T00:00:00Z");
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { return this; }
            public Instant instant() { return now; }
        }
        var clock=new MutableClock(); var limiter=new AuthRateLimitFilter(1,1,clock);
        assertTrue(limiter.allow("client",1)); assertFalse(limiter.allow("client",1));
        clock.now=clock.now.plusSeconds(60); assertTrue(limiter.allow("client",1));
    }
    @Test void localAccountModeCannotBindPublicInterface() {
        assertThrows(IllegalStateException.class,()->new LocalModeGuard(true,"0.0.0.0","local"));
        assertDoesNotThrow(()->new LocalModeGuard(true,"127.0.0.1","local"));
    }
    @Test void productionCannotEnableLocalRegistrationConvenience() {
        assertThrows(IllegalStateException.class,()->new LocalModeGuard(true,"127.0.0.1","production"));
        assertThrows(IllegalStateException.class,()->new LocalModeGuard(true,"127.0.0.1","local,production"));
        assertThrows(IllegalStateException.class,()->new LocalModeGuard(true,"127.0.0.1",""));
        assertDoesNotThrow(()->new LocalModeGuard(false,"0.0.0.0","production"));
    }
}
