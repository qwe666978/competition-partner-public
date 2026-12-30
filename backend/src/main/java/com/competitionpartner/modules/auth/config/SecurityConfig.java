package com.competitionpartner.modules.auth.config;

import com.competitionpartner.common.ApiErrors;
import com.competitionpartner.modules.user.mapper.AccountMapper;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.*;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.*;
import org.springframework.security.web.context.*;
import org.springframework.security.web.csrf.*;
import org.springframework.http.HttpMethod;

@Configuration
public class SecurityConfig {
    @Bean java.time.Clock securityClock() { return java.time.Clock.systemUTC(); }
    @Bean PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(12); }
    @Bean AuthenticationManager authenticationManager(UserDetailsService details,PasswordEncoder encoder) {
        var provider=new DaoAuthenticationProvider(details);
        provider.setPasswordEncoder(encoder);
        return new ProviderManager(provider);
    }
    @Bean SecurityContextRepository contextRepository() { return new HttpSessionSecurityContextRepository(); }
    @Bean CsrfTokenRepository csrfRepository() { return new HttpSessionCsrfTokenRepository(); }
    @Bean SessionAuthenticationStrategy sessionStrategy(CsrfTokenRepository csrfRepository) {
        return new CompositeSessionAuthenticationStrategy(List.of(new ChangeSessionIdAuthenticationStrategy(),new CsrfAuthenticationStrategy(csrfRepository)));
    }
    @Bean SecurityFilterChain security(HttpSecurity http,SecurityContextRepository contexts,CsrfTokenRepository csrf,AccountMapper accounts,SessionPolicy policy,@Value("${app.local-account-mode:false}") boolean localMode) throws Exception {
        http.securityContext(x -> x.securityContextRepository(contexts))
            .csrf(x -> x.csrfTokenRepository(csrf).csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
            .addFilterBefore(new SessionGuardFilter(accounts,policy,localMode),CsrfFilter.class)
            .authorizeHttpRequests(x -> {
                x.requestMatchers(HttpMethod.GET,"/api/v1/features","/api/v1/auth/recovery").permitAll();
                x.requestMatchers(HttpMethod.POST,"/api/v1/auth/recovery/reset","/api/v1/auth/recovery/email").permitAll();
                x.requestMatchers(HttpMethod.GET,"/api/v1/resumes/*").permitAll();
                x.requestMatchers(HttpMethod.HEAD,"/api/v1/resumes/*").permitAll();
                x.requestMatchers(HttpMethod.GET,"/api/v1/competition-categories","/api/v1/matching-cities","/api/v1/matching-sports","/api/v1/matching-games").permitAll();
                x.requestMatchers(HttpMethod.GET,"/api/v1/matching-sports/*/positions").permitAll();
                x.requestMatchers(HttpMethod.GET,"/api/v1/matching-games/*/platforms").permitAll();
                x.requestMatchers(HttpMethod.GET,"/api/v1/matching-games/*/platforms/*/regions").permitAll();
                x.requestMatchers(HttpMethod.GET,"/api/v1/matching-cities/*/venues").permitAll();
                x.requestMatchers(HttpMethod.GET,"/api/v1/recruitment-skills").permitAll();
                x.requestMatchers(HttpMethod.GET,"/api/v1/competitions","/api/v1/competitions/*").permitAll();
                x.requestMatchers(HttpMethod.GET,"/api/v1/competition-links/*").permitAll();
                x.requestMatchers(HttpMethod.GET,"/api/v1/competitions/*/teams","/api/v1/teams","/api/v1/teams/*").permitAll();
                x.requestMatchers("/api/v1/auth/csrf","/api/v1/auth/register","/api/v1/auth/login","/api/v1/auth/logout","/actuator/health").permitAll();
                if (localMode) x.requestMatchers("/v3/api-docs/**","/swagger-ui/**","/swagger-ui.html").permitAll();
                x.requestMatchers("/api/v1/admin/competition-submissions","/api/v1/admin/competition-submissions/**").hasAnyRole("MODERATOR","ADMIN");
                x.requestMatchers("/api/v1/admin/competition-leads","/api/v1/admin/competition-leads/**").hasAnyRole("MODERATOR","ADMIN");
                x.requestMatchers("/api/v1/admin/competition-publication","/api/v1/admin/competition-publication/**").hasAnyRole("MODERATOR","ADMIN");
                x.requestMatchers("/api/v1/admin/archive-appeals","/api/v1/admin/archive-appeals/**").hasAnyRole("MODERATOR","ADMIN");
                x.requestMatchers("/api/v1/admin/team-recruitment-submissions","/api/v1/admin/team-recruitment-submissions/**").hasAnyRole("MODERATOR","ADMIN");
                x.requestMatchers("/api/v1/admin/evidence-review-tasks","/api/v1/admin/evidence-review-tasks/**").hasAnyRole("MODERATOR","ADMIN");
                x.requestMatchers("/api/v1/admin/review-appeal-tasks","/api/v1/admin/review-appeal-tasks/**").hasAnyRole("MODERATOR","ADMIN");
                x.requestMatchers("/api/v1/admin/review-rechecks","/api/v1/admin/review-rechecks/**").hasAnyRole("MODERATOR","ADMIN");
                x.requestMatchers("/api/v1/admin/reports","/api/v1/admin/reports/**").hasAnyRole("MODERATOR","ADMIN");
                x.requestMatchers("/api/v1/admin/**").hasRole("ADMIN");
                x.anyRequest().authenticated();
            })
            .exceptionHandling(x -> x.authenticationEntryPoint((req,res,e) -> ApiErrors.write(req,res,401,"AUTH_REQUIRED","请先登录"))
                .accessDeniedHandler((req,res,e) -> ApiErrors.write(req,res,403,"ACCESS_DENIED","无权执行此操作，或安全凭据已过期")))
            .logout(x -> x.disable());
        return http.build();
    }
}
