package com.competitionpartner.modules.user.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.user.dto.SportConsentDtos.*;
import com.competitionpartner.modules.user.service.SportConsentService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/me/sport-matching-consent")
public class SportConsentController {
 private final SportConsentService service;
 public SportConsentController(SportConsentService service){this.service=service;}
 @GetMapping public ApiResponse<Consent> read(Authentication auth,@RequestParam MultiValueMap<String,String> q){check(q);return ApiResponse.of(service.read(Long.parseLong(auth.getName())));}
 @PutMapping public ApiResponse<Consent> save(Authentication auth,@Valid @RequestBody Update body,@RequestParam MultiValueMap<String,String> q){check(q);return ApiResponse.of(service.save(Long.parseLong(auth.getName()),body));}
 private static void check(MultiValueMap<String,String> q){if(!q.isEmpty())throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");}
}
