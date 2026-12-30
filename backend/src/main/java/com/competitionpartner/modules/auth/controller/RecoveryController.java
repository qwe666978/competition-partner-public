package com.competitionpartner.modules.auth.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.auth.config.SessionLogout;
import com.competitionpartner.modules.auth.dto.RecoveryDtos.*;
import com.competitionpartner.modules.auth.service.*;
import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class RecoveryController {
    private final AccountRecoveryService service;
    public RecoveryController(AccountRecoveryService service){this.service=service;}

    @GetMapping("/auth/recovery")
    public ApiResponse<Capabilities> capabilities(){return ApiResponse.of(service.capabilities());}
    @PostMapping("/auth/recovery/email") @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestReset(@RequestBody @Valid Address body){service.requestReset(body);}
    @PostMapping("/auth/recovery/reset") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@RequestBody @Valid Reset body,HttpServletRequest request,HttpServletResponse response){
        service.reset(body);
        SessionLogout.logout(request,response);
    }

    @GetMapping("/me/recovery")
    public ApiResponse<Status> status(@AuthenticationPrincipal AccountPrincipal actor){
        return ApiResponse.of(service.status(actor));
    }
    @PostMapping("/me/recovery/code")
    public ApiResponse<Issued> generate(@AuthenticationPrincipal AccountPrincipal actor,@RequestBody @Valid Confirm body){
        return ApiResponse.of(service.generate(actor,body));
    }
    @PostMapping("/me/recovery/email") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestVerification(@AuthenticationPrincipal AccountPrincipal actor,@RequestBody @Valid Confirm body){
        service.requestVerification(actor,body);
    }
    @PostMapping("/me/recovery/verify") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verify(@AuthenticationPrincipal AccountPrincipal actor,@RequestBody @Valid Proof body){
        service.verify(actor,body);
    }
}
