package com.competitionpartner.modules.user.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.user.dto.PersonalCooperationDtos.*;
import com.competitionpartner.modules.user.service.PersonalCooperationService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/cooperation-preference")
public class PersonalCooperationController {
    private final PersonalCooperationService service;
    public PersonalCooperationController(PersonalCooperationService service){this.service=service;}
    @GetMapping public ApiResponse<Preference> read(Authentication auth,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        noQuery(query);return ApiResponse.of(service.read(Long.parseLong(auth.getName())));
    }
    @PutMapping public ApiResponse<Preference> update(Authentication auth,@Valid @RequestBody Update input,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        noQuery(query);return ApiResponse.of(service.update(Long.parseLong(auth.getName()),input));
    }
    private static void noQuery(MultiValueMap<String,String> query){if(!query.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");}
}
