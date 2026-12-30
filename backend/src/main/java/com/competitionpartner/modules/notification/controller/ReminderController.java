package com.competitionpartner.modules.notification.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.notification.dto.ReminderDtos.*;
import com.competitionpartner.modules.notification.service.ReminderService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/reminders")
public class ReminderController {
    private final ReminderService service;
    public ReminderController(ReminderService service){this.service=service;}
    private long actor(Authentication auth){return Long.parseLong(auth.getName());}
    @GetMapping
    public ApiResponse<Settings> own(Authentication auth){return ApiResponse.of(service.read(actor(auth)));}
    @PutMapping
    public ApiResponse<Settings> save(Authentication auth,@Valid @RequestBody Change input){
        return ApiResponse.of(service.save(actor(auth),input));
    }
    @PostMapping("/check")
    public ApiResponse<Result> check(Authentication auth,@Valid @RequestBody Check input){
        return ApiResponse.of(service.check(actor(auth),input.expectedVersion()));
    }
}
