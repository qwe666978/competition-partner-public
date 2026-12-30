package com.competitionpartner.modules.auth.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.auth.dto.AccountChanges.*;
import com.competitionpartner.modules.auth.service.*;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class AccountChangeController {
    private final AccountChangeService changes;
    public AccountChangeController(AccountChangeService changes){this.changes=changes;}
    private long id(AccountPrincipal user){return Long.parseLong(user.getUsername());}

    @GetMapping("/me/account-requests")
    public ApiResponse<List<Request>> mine(@AuthenticationPrincipal AccountPrincipal actor){
        return ApiResponse.of(changes.mine(id(actor)));
    }
    @PostMapping("/me/account-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Request> apply(@AuthenticationPrincipal AccountPrincipal actor,@Valid @RequestBody Apply body){
        return ApiResponse.of(changes.apply(actor,body));
    }
    @PostMapping("/me/account-requests/{request}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@AuthenticationPrincipal AccountPrincipal actor,@PathVariable UUID request){
        changes.cancel(id(actor),request.toString());
    }
    @GetMapping("/admin/account-requests")
    public ApiResponse<List<Request>> inbox(@AuthenticationPrincipal AccountPrincipal actor,
            @RequestParam(required=false) String userId){
        return ApiResponse.of(changes.inbox(id(actor), userId));
    }
    @GetMapping("/admin/account-actions")
    public ApiResponse<List<StatusAction>> history(@AuthenticationPrincipal AccountPrincipal actor,
            @RequestParam(required=false) String userId){
        return ApiResponse.of(changes.actions(id(actor), userId));
    }
    @PostMapping("/admin/account-requests/{request}/decision") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(@AuthenticationPrincipal AccountPrincipal actor,@PathVariable UUID request,@Valid @RequestBody Decision input){
        changes.decide(id(actor),request.toString(),input);
    }
    @PostMapping("/admin/account-requests/{request}/restore") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restore(@AuthenticationPrincipal AccountPrincipal actor,@PathVariable UUID request,@Valid @RequestBody Decision input){
        changes.restore(id(actor),request.toString(),input);
    }
}
