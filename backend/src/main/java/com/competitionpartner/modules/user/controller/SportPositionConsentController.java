package com.competitionpartner.modules.user.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.user.dto.SportPositionConsentDtos.*;
import com.competitionpartner.modules.user.service.SportPositionConsentService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/me/sport-position-matching-consent")
public class SportPositionConsentController {
 private final SportPositionConsentService service;
 public SportPositionConsentController(SportPositionConsentService service){this.service=service;}
 @GetMapping public ApiResponse<Consent> read(Authentication auth,@RequestParam MultiValueMap<String,String> q){check(q);return ApiResponse.of(service.read(Long.parseLong(auth.getName())));}
 @PutMapping public ApiResponse<Consent> save(Authentication auth,@Valid @RequestBody Update body,@RequestParam MultiValueMap<String,String> q){check(q);return ApiResponse.of(service.save(Long.parseLong(auth.getName()),body));}
 private static void check(MultiValueMap<String,String> q){if(!q.isEmpty())throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");}
}
