package com.competitionpartner.modules.auth.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.auth.dto.*;
import com.competitionpartner.modules.auth.service.PasswordPolicy;
import com.competitionpartner.modules.auth.config.SessionPolicy;
import com.competitionpartner.modules.auth.config.SessionLogout;
import com.competitionpartner.modules.user.dto.MeResponse;
import com.competitionpartner.modules.user.service.AccountService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AccountService accounts;
    private final AuthenticationManager authenticationManager;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final SecurityContextRepository contextRepository;
    private final SessionPolicy policy;
    public AuthController(AccountService accounts,AuthenticationManager authenticationManager,SessionAuthenticationStrategy sessionStrategy,SecurityContextRepository contextRepository,SessionPolicy policy) {
        this.accounts=accounts; this.authenticationManager=authenticationManager; this.sessionStrategy=sessionStrategy; this.contextRepository=contextRepository; this.policy=policy;
    }
    record CsrfResponse(String token,String headerName) {}
    @GetMapping("/csrf") public ApiResponse<CsrfResponse> csrf(CsrfToken token) {
        return ApiResponse.of(new CsrfResponse(token.getToken(),token.getHeaderName()));
    }
    @PostMapping("/register") @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<MeResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.of(accounts.register(request));
    }
    @PostMapping("/logout") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request,HttpServletResponse response) { SessionLogout.logout(request,response); }
    @PostMapping("/login") public ApiResponse<MeResponse> login(@Valid @RequestBody LoginRequest input,HttpServletRequest request,HttpServletResponse response) {
        PasswordPolicy.validate(input.password());
        var authentication = authenticationManager.authenticate(
            UsernamePasswordAuthenticationToken.unauthenticated(AccountService.normalizeEmail(input.email()), input.password()));
        sessionStrategy.onAuthentication(authentication,request,response);
        policy.recordLogin(request);
        var context=SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context,request,response);
        return ApiResponse.of(accounts.me(Long.parseLong(authentication.getName())));
    }
}
