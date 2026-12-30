package com.competitionpartner.modules.auth.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.auth.config.SessionPolicy;
import com.competitionpartner.modules.auth.config.SessionLogout;
import com.competitionpartner.modules.auth.dto.*;
import com.competitionpartner.modules.auth.service.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me")
public class AccountSecurityController {
    private final AccountSecurityService security;
    private final SessionPolicy policy;
    public AccountSecurityController(AccountSecurityService security,SessionPolicy policy) { this.security=security; this.policy=policy; }
    @GetMapping("/security") public ApiResponse<SessionPolicy.SessionInfo> info(HttpServletRequest request) {
        return ApiResponse.of(policy.info(request.getSession(false)));
    }
    @PostMapping("/password") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(Authentication authentication,@Valid @RequestBody PasswordChangeRequest input,HttpServletRequest request,HttpServletResponse response) {
        security.changePassword((AccountPrincipal)authentication.getPrincipal(),input.currentPassword(),input.newPassword());
        logout(authentication,request,response);
    }
    @PostMapping("/sessions/revoke") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(Authentication authentication,@Valid @RequestBody RevokeSessionsRequest input,HttpServletRequest request,HttpServletResponse response) {
        security.revokeSessions((AccountPrincipal)authentication.getPrincipal(),input.currentPassword());
        logout(authentication,request,response);
    }
    private static void logout(Authentication authentication,HttpServletRequest request,HttpServletResponse response) {
        SessionLogout.logout(request,response);
    }
}
