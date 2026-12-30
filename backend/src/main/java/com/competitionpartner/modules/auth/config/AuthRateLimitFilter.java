package com.competitionpartner.modules.auth.config;

import com.competitionpartner.common.ApiErrors;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Bounded single-instance limiter. Forwarded headers are deliberately not trusted. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE+10)
public class AuthRateLimitFilter extends OncePerRequestFilter {
    @Value("${app.review-windows.reads-per-minute:60}") private int reviewWindowReads=60;
    @Value("${app.review-windows.writes-per-minute:5}") private int reviewWindowWrites=5;
    @Value("${app.public-resumes.reads-per-minute:60}") private int publicResumeReads=60;
    @Value("${app.position-experience-draft.reads-per-minute:60}") private int positionExperienceReads=60;
    @Value("${app.personal-location.reads-per-minute:60}") private int personalLocationReads=60;
    @Value("${app.personal-location.writes-per-minute:5}") private int personalLocationWrites=5;
    @Value("${app.recommendations.reads-per-minute:30}") private int recommendationReads=30;
    @Value("${app.teams.preview-reads-per-minute:30}") private int draftPreviewReads=30;
    @Value("${app.matching.setup-reads-per-minute:30}") private int matchingSetupReads=30;
    @Value("${app.recommendation-sharing.writes-per-minute:5}") private int recommendationSharingWrites=5;
    private final Map<String,Window> windows=new HashMap<>();
    @Value("${app.experiences.reads-per-minute:60}") private int experienceReads=60;
    @Value("${app.experiences.writes-per-minute:5}") private int experienceWrites=5;
    @Value("${app.experience-matching-settings.reads-per-minute:60}") private int experienceSettingsReads=60;
    @Value("${app.experience-matching-settings.writes-per-minute:5}") private int experienceSettingsWrites=5;
    private final int registrations;
    private final int logins;
    private final int securityActions;
    private final int outboundLinks;
    private final int leadSubmissions;
    private final int archiveAppeals;
    private final Clock clock;
    @Value("${app.matching-preview.reads-per-minute:30}") private int matchingPreviewReads=30;
    @Value("${app.teams.actions-per-minute:20}") private int teamActions=20;
    @Value("${app.team-discovery.requests-per-minute:60}") private int teamDiscovery=60;
    @Value("${app.matching-consent.reads-per-minute:60}") private int consentReads=60;
    @Value("${app.matching-consent.writes-per-minute:5}") private int consentWrites=5;
    @Value("${app.discovery-settings.reads-per-minute:60}") private int discoveryReads=60;
    @Value("${app.discovery-settings.writes-per-minute:5}") private int discoveryWrites=5;
    @Value("${app.team-matching-draft.reads-per-minute:60}") private int matchingDraftReads=60;
    @Value("${app.team-schedule-draft.reads-per-minute:60}") private int scheduleDraftReads=60;
    @Value("${app.position-time-draft.reads-per-minute:60}") private int positionTimeReads=60;
    @Value("${app.position-cooperation-draft.reads-per-minute:60}") private int positionCooperationReads=60;
    @Value("${app.personal-cooperation.reads-per-minute:60}") private int personalCooperationReads=60;
    @Value("${app.personal-cooperation.writes-per-minute:5}") private int personalCooperationWrites=5;
    @Value("${app.position-location-draft.reads-per-minute:60}") private int positionLocationReads=60;
    @Value("${app.city-catalog.reads-per-minute:60}") private int cityReads=60;
    @Value("${app.city-catalog.writes-per-minute:10}") private int cityWrites=10;
    @Value("${app.sport-catalog.reads-per-minute:60}") private int sportReads=60;
    @Value("${app.sport-catalog.writes-per-minute:10}") private int sportWrites=10;
    @Value("${app.game-catalog.reads-per-minute:60}") private int gameReads=60;
    @Value("${app.game-catalog.writes-per-minute:10}") private int gameWrites=10;
    @Value("${app.game-platforms.reads-per-minute:60}") private int gamePlatformReads=60;
    @Value("${app.game-platforms.writes-per-minute:10}") private int gamePlatformWrites=10;
    @Value("${app.game-regions.reads-per-minute:60}") private int gameRegionReads=60;
    @Value("${app.game-regions.writes-per-minute:10}") private int gameRegionWrites=10;
    @Value("${app.sport-positions.reads-per-minute:60}") private int sportPositionReads=60;
    @Value("${app.sport-positions.writes-per-minute:10}") private int sportPositionWrites=10;
    @Value("${app.sport-venues.reads-per-minute:60}") private int sportVenueReads=60;
    @Value("${app.sport-venues.writes-per-minute:10}") private int sportVenueWrites=10;
    @Value("${app.sport-level-scales.reads-per-minute:60}") private int sportLevelScaleReads=60;
    @Value("${app.sport-level-scales.writes-per-minute:10}") private int sportLevelScaleWrites=10;
    @Value("${app.personal-sport.reads-per-minute:60}") private int personalSportReads=60;
    @Value("${app.personal-sport.writes-per-minute:5}") private int personalSportWrites=5;
    @Value("${app.personal-game.reads-per-minute:60}") private int personalGameReads=60;
    @Value("${app.personal-game.writes-per-minute:5}") private int personalGameWrites=5;
    @Value("${app.personal-game-regions.reads-per-minute:60}") private int personalGameRegionReads=60;
    @Value("${app.personal-game-regions.writes-per-minute:5}") private int personalGameRegionWrites=5;
    @Value("${app.personal-game-platforms.reads-per-minute:60}") private int personalGamePlatformReads=60;
    @Value("${app.personal-game-platforms.writes-per-minute:5}") private int personalGamePlatformWrites=5;
    @Value("${app.game-consent.reads-per-minute:60}") private int gameConsentReads=60;
    @Value("${app.game-consent.writes-per-minute:5}") private int gameConsentWrites=5;
    @Value("${app.game-region-consent.reads-per-minute:60}") private int gameRegionConsentReads=60;
    @Value("${app.game-region-consent.writes-per-minute:5}") private int gameRegionConsentWrites=5;
    @Value("${app.game-platform-consent.reads-per-minute:60}") private int gamePlatformConsentReads=60;
    @Value("${app.game-platform-consent.writes-per-minute:5}") private int gamePlatformConsentWrites=5;
    @Value("${app.personal-sport-positions.reads-per-minute:60}") private int personalPositionReads=60;
    @Value("${app.personal-sport-positions.writes-per-minute:5}") private int personalPositionWrites=5;
    @Value("${app.personal-sport-venues.reads-per-minute:60}") private int personalVenueReads=60;
    @Value("${app.personal-sport-venues.writes-per-minute:5}") private int personalVenueWrites=5;
    @Value("${app.personal-sport-levels.reads-per-minute:60}") private int personalLevelReads=60;
    @Value("${app.personal-sport-levels.writes-per-minute:5}") private int personalLevelWrites=5;
    @Autowired
    public AuthRateLimitFilter(@Value("${app.auth-rate-limit.registrations-per-minute:10}") int registrations,
                              @Value("${app.auth-rate-limit.logins-per-minute:30}") int logins,
                              @Value("${app.auth-rate-limit.security-actions-per-minute:5}") int securityActions,
                              @Value("${app.outbound-links.requests-per-minute:30}") int outboundLinks,
                              @Value("${app.competition-leads.submissions-per-minute:10}") int leadSubmissions,
                              @Value("${app.archive-appeals.submissions-per-minute:10}") int archiveAppeals) {
        this(registrations,logins,securityActions,outboundLinks,leadSubmissions,archiveAppeals,Clock.systemUTC());
    }
    public AuthRateLimitFilter(int registrations,int logins,int securityActions) { this(registrations,logins,securityActions,30,10,10,Clock.systemUTC()); }
    AuthRateLimitFilter(int registrations,int logins,Clock clock) { this(registrations,logins,5,30,10,10,clock); }
    private AuthRateLimitFilter(int registrations,int logins,int securityActions,int outboundLinks,int leadSubmissions,int archiveAppeals,Clock clock) {
        this.registrations=registrations; this.logins=logins; this.securityActions=securityActions; this.outboundLinks=outboundLinks; this.clock=clock;
        this.leadSubmissions=leadSubmissions;
        this.archiveAppeals=archiveAppeals;
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException, IOException {
        String path=request.getServletPath();
        if(path.matches("/api/v1/(?:(?:admin/)?matching-games/[^/]+/competition-options(?:/[^/]+/[^/]+)?|me/(?:game-permissions|game-profiles(?:/[^/]+)?|teams/[^/]+/game-jobs(?:/[^/]+)?))")){
            boolean read="GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
            if(!allow(request.getRemoteAddr()+(read?"/esports-options-read":"/esports-options-write"),read?gameReads:gameWrites)){
                response.setHeader("Retry-After","60");
                ApiErrors.write(request,response,429,"RATE_LIMITED","电竞资料操作过于频繁，请稍后重试");return;
            }
        }
        if ("GET".equals(request.getMethod()) && path.matches("/api/v1/me/teams/[^/]+/recruitment-draft/preview")
            && !allow(request.getRemoteAddr()+"/draft-preview",draftPreviewReads)) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","招募预览过于频繁，请稍后重试");
            return;
        }
        if ("GET".equals(request.getMethod()) && path.equals("/api/v1/me/matching-setup")
            && !allow(request.getRemoteAddr()+"/matching-setup",matchingSetupReads)) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","匹配检查过于频繁，请稍后重试");
            return;
        }
        boolean recommendation=path.startsWith("/api/v1/me/recommendations/") || path.matches("/api/v1/me/teams/[^/]+/(?:recommendations/[^/]+|recommendation-positions)");
        if("GET".equals(request.getMethod()) && recommendation && !allow(request.getRemoteAddr()+"/recommendations",recommendationReads)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","推荐读取过于频繁，请稍后手动重试");return;}
        if(path.equals("/api/v1/me/recommendation-sharing") && ("GET".equals(request.getMethod()) || "PUT".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/recommendation-sharing/"+request.getMethod(),"PUT".equals(request.getMethod())?recommendationSharingWrites:60)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","摘要授权操作过于频繁，请稍后重试");return;}
        if (path.matches("/api/v1/me/sport-level-preferences(?:/[^/]+(?:/available-scale)?)?") &&
                ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/personal-sport-level-read",personalLevelReads)) ||
                 ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/personal-sport-level-write",personalLevelWrites)))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","私人运动水平操作过于频繁，请稍后重试");return;
        }
        boolean scaleRead=path.matches("/api/v1/admin/matching-sports/[^/]+/level-scales(?:/[^/]+)?")
                && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()));
        boolean scaleWrite=(path.matches("/api/v1/admin/matching-sports/[^/]+/level-scales") && "POST".equals(request.getMethod()))
                || (path.matches("/api/v1/admin/matching-sports/[^/]+/level-scales/[^/]+/state") && "PUT".equals(request.getMethod()));
        if ((scaleRead && !allow(request.getRemoteAddr()+"/sport-level-scale-read",sportLevelScaleReads))
                || (scaleWrite && !allow(request.getRemoteAddr()+"/sport-level-scale-write",sportLevelScaleWrites))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","运动水平量表操作过于频繁，请稍后重试");return;
        }
        if(path.matches("/api/v1/me/game-region-preferences(?:/[^/]+)?") &&
                ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/personal-game-region-read",personalGameRegionReads)) ||
                 ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/personal-game-region-write",personalGameRegionWrites)))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","私人游戏区服意愿操作过于频繁，请稍后重试");return;
        }
        if(path.matches("/api/v1/me/game-platform-preferences(?:/[^/]+)?") &&
                ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/personal-game-platform-read",personalGamePlatformReads)) ||
                 ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/personal-game-platform-write",personalGamePlatformWrites)))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","私人游戏平台意愿操作过于频繁，请稍后重试");return;
        }
        if(path.matches("/api/v1/me/sport-position-preferences(?:/[^/]+)?") &&
                ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/personal-sport-position-read",personalPositionReads)) ||
                 ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/personal-sport-position-write",personalPositionWrites)))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","位置意愿操作过于频繁，请稍后重试");return;
        }
        boolean positionList=path.matches("/api/v1/(admin/)?matching-sports/[^/]+/positions");
        boolean platformList=path.matches("/api/v1/(admin/)?matching-games/[^/]+/platforms");
        boolean regionList=path.matches("/api/v1/(admin/)?matching-games/[^/]+/platforms/[^/]+/regions");
        boolean regionWrite=(path.matches("/api/v1/admin/matching-games/[^/]+/platforms/[^/]+/regions") && "POST".equals(request.getMethod()))
                || (path.matches("/api/v1/admin/matching-games/[^/]+/platforms/[^/]+/regions/[^/]+/(name|state)") && "PUT".equals(request.getMethod()));
        if ((regionList && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()))
                && !allow(request.getRemoteAddr()+"/game-region-read",gameRegionReads))
                || (regionWrite && !allow(request.getRemoteAddr()+"/game-region-write",gameRegionWrites))) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","游戏区服操作过于频繁，请稍后重试");return;
        }
        boolean platformWrite=(path.matches("/api/v1/admin/matching-games/[^/]+/platforms") && "POST".equals(request.getMethod()))
                || (path.matches("/api/v1/admin/matching-games/[^/]+/platforms/[^/]+/(name|state)") && "PUT".equals(request.getMethod()));
        if ((platformList && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()))
                && !allow(request.getRemoteAddr()+"/game-platform-read",gamePlatformReads))
                || (platformWrite && !allow(request.getRemoteAddr()+"/game-platform-write",gamePlatformWrites))) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","游戏平台操作过于频繁，请稍后重试");return;
        }
        boolean venueList=path.matches("/api/v1/(admin/)?matching-cities/[^/]+/venues");
        boolean personalVenueList=path.matches("/api/v1/me/sport-venue-preferences(?:/[^/]+)?");
        boolean personalVenueWrite=path.matches("/api/v1/me/sport-venue-preferences/[^/]+") && "PUT".equals(request.getMethod());
        if ((personalVenueList && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/personal-venue-read",personalVenueReads))
                || (personalVenueWrite && !allow(request.getRemoteAddr()+"/personal-venue-write",personalVenueWrites))) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","私人可达场地操作过于频繁，请稍后重试");return;
        }
        boolean venueWrite=(path.matches("/api/v1/admin/matching-cities/[^/]+/venues") && "POST".equals(request.getMethod()))
                || (path.matches("/api/v1/admin/matching-cities/[^/]+/venues/[^/]+/(name|state)") && "PUT".equals(request.getMethod()));
        if ((venueList && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()))
                && !allow(request.getRemoteAddr()+"/sport-venue-read",sportVenueReads))
                || (venueWrite && !allow(request.getRemoteAddr()+"/sport-venue-write",sportVenueWrites))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","体育场地词典操作过于频繁，请稍后重试");return;
        }
        boolean positionWrite=(path.matches("/api/v1/admin/matching-sports/[^/]+/positions") && "POST".equals(request.getMethod()))
                || (path.matches("/api/v1/admin/matching-sports/[^/]+/positions/[^/]+/(name|state)") && "PUT".equals(request.getMethod()));
        if ((positionList && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()))
                && !allow(request.getRemoteAddr()+"/sport-position-read",sportPositionReads))
                || (positionWrite && !allow(request.getRemoteAddr()+"/sport-position-write",sportPositionWrites))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","运动位置操作过于频繁，请稍后重试");
            return;
        }
        if(path.equals("/api/v1/me/sport-position-matching-consent") && ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/sport-position-consent-read",personalSportReads)) || ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/sport-position-consent-write",personalSportWrites)))){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","运动位置授权操作过于频繁，请稍后重试");return;}
        if(path.equals("/api/v1/me/sport-level-matching-consent") && ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/sport-level-consent-read",personalSportReads)) || ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/sport-level-consent-write",personalSportWrites)))){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","运动水平授权操作过于频繁，请稍后重试");return;}
        if(path.equals("/api/v1/me/sport-time-matching-consent") && ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/sport-time-consent-read",personalSportReads)) || ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/sport-time-consent-write",personalSportWrites)))){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","体育时间授权操作过于频繁，请稍后重试");return;}
        if(path.equals("/api/v1/me/sport-venue-matching-consent") && ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/sport-venue-consent-read",personalSportReads)) || ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/sport-venue-consent-write",personalSportWrites)))){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","体育场地授权操作过于频繁，请稍后重试");return;}
        if(path.equals("/api/v1/me/sport-matching-consent") && ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/sport-consent-read",personalSportReads)) || ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/sport-consent-write",personalSportWrites)))){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","运动项目授权操作过于频繁，请稍后重试");return;}
        if(path.equals("/api/v1/me/sport-preference") && ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/personal-sport-read",personalSportReads)) || ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/personal-sport-write",personalSportWrites)))){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","运动意愿操作过于频繁，请稍后重试");return;}
        if(path.equals("/api/v1/me/game-region-matching-consent") &&
                ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/game-region-consent-read",gameRegionConsentReads)) ||
                 ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/game-region-consent-write",gameRegionConsentWrites)))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","游戏区服授权操作过于频繁，请稍后重试");return;
        }
        if(path.equals("/api/v1/me/game-platform-matching-consent") &&
                ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/game-platform-consent-read",gamePlatformConsentReads)) ||
                 ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/game-platform-consent-write",gamePlatformConsentWrites)))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","游戏平台授权操作过于频繁，请稍后重试");return;
        }
        if(path.equals("/api/v1/me/game-matching-consent") &&
                ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/game-consent-read",gameConsentReads)) ||
                 ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/game-consent-write",gameConsentWrites)))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","游戏意愿授权操作过于频繁，请稍后重试");return;
        }
        if(path.equals("/api/v1/me/game-preference") &&
           ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/personal-game-read",personalGameReads)) ||
            ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/personal-game-write",personalGameWrites)))) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","游戏参与意愿操作过于频繁，请稍后重试");
            return;
        }
        if(((path.equals("/api/v1/matching-games") || path.equals("/api/v1/admin/matching-games")) && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/game-read",gameReads)) ||
           ((path.equals("/api/v1/admin/matching-games") && "POST".equals(request.getMethod()) || path.matches("/api/v1/admin/matching-games/[^/]+/(state|name)") && "PUT".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/game-write",gameWrites))){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","游戏词典操作过于频繁，请稍后重试");return;}
        if(((path.equals("/api/v1/matching-sports") || path.equals("/api/v1/admin/matching-sports")) && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/sport-read",sportReads)) ||
           ((path.equals("/api/v1/admin/matching-sports") && "POST".equals(request.getMethod()) || path.matches("/api/v1/admin/matching-sports/[^/]+/(state|name)") && "PUT".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/sport-write",sportWrites))){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","运动项目词典操作过于频繁，请稍后重试");return;}
        if(path.equals("/api/v1/me/experience-matching-settings") &&
            ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/experience-settings-read",experienceSettingsReads)) ||
             ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/experience-settings-write",experienceSettingsWrites)))) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","经验设置操作过于频繁，请稍后重试");return;
        }
        if((path.matches("/api/v1/me/teams/[^/]+/reviews/[^/]+(?:/(?:eligibility|score-sharing|appeal-decision))?") || path.matches("/api/v1/me/teams/[^/]+/received-reviews/[^/]+(?:/(?:appeal-window|appeal(?:/(?:review-authorization|decision))?))?") || path.matches("/api/v1/admin/review-appeal-tasks(?:/[^/]+(?:/(?:claim|decision))?)?") || path.matches("/api/v1/me/teams/[^/]+/cooperation-windows/[^/]+(?:/preparation-check)?") || path.matches("/api/v1/me(?:/teams/[^/]+)?/cooperation-partners")) &&
            ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/review-window-read",reviewWindowReads)) ||
            ("POST".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/review-window-write",reviewWindowWrites)))){
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","本机的评价或申诉操作过于频繁，请等 60 秒后重试。");return;
        }
        if(path.matches("/api/v1/resumes/[^/]+") && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()))
            && !allow(request.getRemoteAddr()+"/public-resume-read",publicResumeReads)) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","公开履历读取过于频繁，请稍后重试");return;
        }
        if(path.matches("/api/v1/admin/evidence-review-tasks(?:/[^/]+(?:/(?:claim|decision|files/[^/]+/download))?)?") &&
          ((("GET".equals(request.getMethod())||"HEAD".equals(request.getMethod()))&&!allow(request.getRemoteAddr()+"/experience-read",experienceReads)) || ("POST".equals(request.getMethod())&&!allow(request.getRemoteAddr()+"/experience-write",experienceWrites)))){
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","审核访问过于频繁，请稍后重试");return;
        }
        if((path.equals("/api/v1/me/resume-publication") || path.matches("/api/v1/me/experiences(?:/[^/]+(?:/(?:revisions(?:/[^/]+/(?:team-link|event-link|awards|evidence(?:/[^/]+/download)?|evidence-reviews(?:/[^/]+(?:/withdraw)?)?))?|source-settings|verification-settings|award-verification-settings|publication(?:/withdraw)?|publication-settings(?:/preview)?|team-link|team-link-candidates|event-link|event-link-candidates|awards(?:/[^/]+(?:/remove)?)?))?)?")) &&
           ((("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/experience-read",experienceReads)) ||
            (("POST".equals(request.getMethod()) || "PATCH".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/experience-write",experienceWrites)))) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","经历操作过于频繁，请稍后重试");return;
        }
        if(((path.equals("/api/v1/matching-cities") || path.equals("/api/v1/admin/matching-cities")) && "GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/city-read",cityReads)) ||
          ((path.equals("/api/v1/admin/matching-cities") && "POST".equals(request.getMethod()) || path.matches("/api/v1/admin/matching-cities/[^/]+/state") && "PUT".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/city-write",cityWrites))){
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","城市词典操作过于频繁，请稍后重试");return;
        }
        if(path.equals("/api/v1/me/location-preference") && (("GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/personal-location-read",personalLocationReads)) || ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/personal-location-write",personalLocationWrites)))){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","个人城市操作过于频繁，请稍后重试");return;}
        if(path.equals("/api/v1/me/cooperation-preference") &&
           (("GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/personal-cooperation-read",personalCooperationReads)) ||
            ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/personal-cooperation-write",personalCooperationWrites)))) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","个人合作方式操作过于频繁，请稍后重试");return;
        }
        if("GET".equals(request.getMethod()) && (path.equals("/api/v1/me/matches/positions") || path.matches("/api/v1/me/matches/teams/[^/]+/positions/[^/]+") || path.matches("/api/v1/me/teams/[^/]+/candidate-discovery")) && !allow(request.getRemoteAddr()+"/matching-preview",matchingPreviewReads)) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","匹配预览读取过于频繁，请稍后重试");return;
        }
        boolean positionExperienceDraft=path.matches("/api/v1/me/teams/[^/]+/position-experience-draft");
        if(positionExperienceDraft && "GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/position-experience-read",positionExperienceReads)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","岗位经验读取过于频繁，请稍后重试");return;}
        boolean positionLocationDraft=path.matches("/api/v1/me/teams/[^/]+/position-location-draft");
        if(positionLocationDraft && "GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/position-location-draft-read",positionLocationReads)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","岗位地点条件读取过于频繁，请稍后重试");return;}
        boolean positionCooperationDraft=path.matches("/api/v1/me/teams/[^/]+/position-cooperation-draft");
        if(positionCooperationDraft && "GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/position-cooperation-draft-read",positionCooperationReads)) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","岗位合作方式读取过于频繁，请稍后重试");return;
        }
        boolean positionTimeDraft=path.matches("/api/v1/me/teams/[^/]+/position-time-draft");
        if(positionTimeDraft && "GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/position-time-draft-read",positionTimeReads)) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","岗位时间要求读取过于频繁，请稍后重试");return;
        }
        boolean positionSportLevelDraft=path.matches("/api/v1/me/teams/[^/]+/positions/[^/]+/sport-level-draft(?:/available-scale)?");
        if(positionSportLevelDraft && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/position-sport-level-read",scheduleDraftReads)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","岗位运动水平草稿读取过于频繁，请稍后重试");return;}
        boolean positionSportDraft=path.matches("/api/v1/me/teams/[^/]+/positions/[^/]+/sport-draft");
        if(positionSportDraft && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/position-sport-read",scheduleDraftReads)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","岗位运动位置草稿读取过于频繁，请稍后重试");return;}
        boolean sportVenueDraft=path.matches("/api/v1/me/teams/[^/]+/sport-venue-draft");
        if(sportVenueDraft && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/team-sport-venue-read",scheduleDraftReads)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","体育场地草稿读取过于频繁，请稍后重试");return;}
        boolean gameRegionDraft=path.matches("/api/v1/me/teams/[^/]+/game-region-draft");
        if(gameRegionDraft && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/team-game-region-read",scheduleDraftReads)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","游戏区服草稿读取过于频繁，请稍后重试");return;}
        boolean gamePlatformDraft=path.matches("/api/v1/me/teams/[^/]+/game-platform-draft");
        if(gamePlatformDraft && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/team-game-platform-read",scheduleDraftReads)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","游戏平台草稿读取过于频繁，请稍后重试");return;}
        boolean gameDraft=path.matches("/api/v1/me/teams/[^/]+/game-draft");
        if(gameDraft && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/team-game-read",scheduleDraftReads)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","游戏要求草稿读取过于频繁，请稍后重试");return;}
        boolean sportDraft=path.matches("/api/v1/me/teams/[^/]+/sport-draft");
        if(sportDraft && ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) && !allow(request.getRemoteAddr()+"/team-sport-read",scheduleDraftReads)){response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","运动项目草稿读取过于频繁，请稍后重试");return;}
        boolean scheduleDraft=path.matches("/api/v1/me/teams/[^/]+/schedule-draft");
        if(scheduleDraft && "GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/team-schedule-draft-read",scheduleDraftReads)) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","团队时段读取过于频繁，请稍后重试");return;
        }
        boolean matchingDraft=path.matches("/api/v1/me/teams/[^/]+/matching-draft");
        if(matchingDraft && "GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/team-matching-draft-read",matchingDraftReads)) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","团队匹配条件读取过于频繁，请稍后重试");return;
        }
        if(path.equals("/api/v1/me/discovery-settings") &&
           (("GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/discovery-settings-read",discoveryReads)) ||
            ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/discovery-settings-write",discoveryWrites)))) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","发现设置操作过于频繁，请稍后重试");return;
        }
        if(path.equals("/api/v1/me/matching-consent") &&
           (("GET".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/matching-consent-read",consentReads)) ||
            ("PUT".equals(request.getMethod()) && !allow(request.getRemoteAddr()+"/matching-consent-write",consentWrites)))) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","匹配授权操作过于频繁，请稍后重试");return;
        }
        if ("GET".equals(request.getMethod()) && (path.equals("/api/v1/teams") || path.equals("/api/v1/teams/active-competitions")
                || path.equals("/api/v1/recruitment-skills")) && !allow(request.getRemoteAddr()+"/team-discovery",teamDiscovery)) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","招募查询过于频繁，请稍后重试");return;
        }
        boolean teamAction=path.matches("/api/v1/competitions/[^/]+/teams") || path.matches("/api/v1/me/teams/[^/]+/(?:dissolve|close-recruitment|complete|source-migrations)") || path.matches("/api/v1/me/team-memberships/[^/]+/leave") || path.matches("/api/v1/me/teams/[^/]+/memberships/[^/]+/remove");
        boolean teamDraft=("POST".equals(request.getMethod()) && path.matches("/api/v1/me/teams/[^/]+/recruitment-draft/revise")) || ("PUT".equals(request.getMethod()) && path.matches("/api/v1/me/teams/[^/]+/recruitment-draft")) || ("POST".equals(request.getMethod()) && (path.matches("/api/v1/me/teams/[^/]+/recruitment-submissions(?:/[^/]+/withdraw)?") || path.matches("/api/v1/admin/team-recruitment-submissions/[^/]+/(?:claim|reject|approve)")));
        teamDraft=teamDraft || ("POST".equals(request.getMethod()) && (path.matches("/api/v1/me/teams/[^/]+/captain-transfers") || path.matches("/api/v1/me/captain-transfers/[^/]+/(?:withdraw|reject|accept)")));
        teamDraft=teamDraft || ("POST".equals(request.getMethod()) && (path.matches("/api/v1/teams/[^/]+/applications") || path.matches("/api/v1/me/team-applications/[^/]+/withdraw")));
        if(("PUT".equals(request.getMethod()) || "DELETE".equals(request.getMethod())) && (path.matches("/api/v1/me/blocks/[^/]+") || path.equals("/api/v1/me/invitation-settings")) && !allow(request.getRemoteAddr()+"/blocks",securityActions)) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","隐私设置操作过于频繁，请稍后重试");return;
        }
        teamDraft=teamDraft || ("POST".equals(request.getMethod()) && path.matches("/api/v1/me/teams/[^/]+/applications/[^/]+/(?:reject|approve)"));
        teamDraft=teamDraft || ("POST".equals(request.getMethod()) && (path.matches("/api/v1/me/teams/[^/]+/invitations") || path.matches("/api/v1/me/team-invitations/[^/]+/(?:withdraw|reject|accept)")));
        boolean readiness="GET".equals(request.getMethod()) && (path.matches("/api/v1/admin/team-recruitment-submissions/[^/]+/readiness") || path.matches("/api/v1/me/teams/[^/]+/source-migration-preview"));
        if ((("POST".equals(request.getMethod()) && teamAction) || teamDraft || readiness || ((matchingDraft || scheduleDraft || gameRegionDraft || gamePlatformDraft || gameDraft || sportVenueDraft || sportDraft || positionSportDraft || positionSportLevelDraft || positionTimeDraft || positionCooperationDraft || positionLocationDraft || positionExperienceDraft) && "PUT".equals(request.getMethod()))) && !allow(request.getRemoteAddr()+"/team-actions",teamActions)) {
            response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","团队操作过于频繁，请稍后重试");return;
        }
        boolean appealAction=path.matches("/api/v1/me/competition-drafts/[^/]+/archive-appeals") || path.matches("/api/v1/admin/archive-appeals/[^/]+/decision");
        if ("POST".equals(request.getMethod()) && appealAction && !allow(request.getRemoteAddr()+"/archive-appeals",archiveAppeals)) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","申诉操作过于频繁，请稍后重试");
            return;
        }
        if ("POST".equals(request.getMethod()) && path.equals("/api/v1/competition-leads") && !allow(request.getRemoteAddr()+"/competition-leads",leadSubmissions)) {
            response.setHeader("Retry-After","60");
            ApiErrors.write(request,response,429,"RATE_LIMITED","线索提交过于频繁，请稍后重试");
            return;
        }
        if ("GET".equals(request.getMethod()) && path.matches("/api/v1/competition-links/[^/]+")) {
            if (!allow(request.getRemoteAddr()+"/competition-links",outboundLinks)) {
                response.setHeader("Retry-After","60");
                ApiErrors.write(request,response,429,"RATE_LIMITED","链接检查过于频繁，请稍后重试");
                return;
            }
        }
        if(path.matches("/api/v1/(?:me/(?:reports|review-summary|teams/[^/]+/reviews/[^/]+/summary-consent|review-followups/.*)|admin/(?:(?:reports|overview)(?:/.*)?|review-rechecks(?:/.*)?|review-appeal-tasks/[^/]+/notes|account-requests(?:/.*)?|account-actions))")){
            boolean read="GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
            if(!allow(request.getRemoteAddr()+(read?"/governance-reads":"/governance-actions"),read?120:30)){
                response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","审核或授权操作过于频繁，请稍后重试");return;
            }
        }
        if(path.equals("/api/v1/me/reminders") || path.equals("/api/v1/me/reminders/check")){
            boolean read="GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
            // 自动检查不能占用手动撤销开关的次数。三个入口分别限频。
            String bucket=read?"/reminder-reads":path.endsWith("/check")?"/reminder-checks":"/reminder-settings";
            if(!allow(request.getRemoteAddr()+bucket,read?60:20)){
                response.setHeader("Retry-After","60");ApiErrors.write(request,response,429,"RATE_LIMITED","提醒操作过于频繁，请稍后再试");return;
            }
        }
        boolean securityAction=path.startsWith("/api/v1/auth/recovery/") || path.startsWith("/api/v1/me/recovery/") ||
            path.startsWith("/api/v1/me/account-requests") || path.equals("/api/v1/me/password") || path.equals("/api/v1/me/sessions/revoke");
        if ("POST".equals(request.getMethod()) && (securityAction || path.equals("/api/v1/auth/register") || path.equals("/api/v1/auth/login"))) {
            String key=request.getRemoteAddr()+(securityAction?"/account-security":path);
            int limit=securityAction?securityActions:(path.endsWith("register")?registrations:logins);
            if (!allow(key,limit)) {
                response.setHeader("Retry-After","60");
                ApiErrors.write(request,response,429,"RATE_LIMITED","操作过于频繁，请稍后重试");
                return;
            }
        }
        chain.doFilter(request,response);
    }
    synchronized boolean allow(String key,int limit) {
        long minute=clock.millis()/60_000;
        windows.entrySet().removeIf(x -> x.getValue().minute()!=minute);
        Window window=windows.get(key);
        if (window==null && windows.size()>=20_000) return false;
        int count=window==null?0:window.count();
        if (count>=limit) return false;
        windows.put(key,new Window(minute,count+1));
        return true;
    }
    private record Window(long minute,int count) {}
}
