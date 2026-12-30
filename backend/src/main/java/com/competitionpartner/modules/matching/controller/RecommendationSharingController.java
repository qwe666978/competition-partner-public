package com.competitionpartner.modules.matching.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.matching.service.RecommendationSharingService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/recommendation-sharing")
public class RecommendationSharingController {
    private final RecommendationSharingService service;
    public RecommendationSharingController(RecommendationSharingService service){this.service=service;}
    @GetMapping public ApiResponse<RecommendationSharingService.Settings> read(Authentication auth,@RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.read(Long.parseLong(auth.getName())));}
    @PutMapping public ApiResponse<RecommendationSharingService.Settings> save(Authentication auth,@Valid @RequestBody RecommendationSharingService.Update input,@RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.save(Long.parseLong(auth.getName()),input));}
    private static void check(MultiValueMap<String,String> query){if(!query.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");}
}
