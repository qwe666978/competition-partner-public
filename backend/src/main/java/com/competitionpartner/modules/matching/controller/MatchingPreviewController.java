package com.competitionpartner.modules.matching.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.matching.dto.MatchingPreview;
import com.competitionpartner.modules.matching.service.MatchingPreviewService;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/matches/teams/{team}/positions/{code}")
public class MatchingPreviewController {
    private final MatchingPreviewService previews;
    public MatchingPreviewController(MatchingPreviewService previews){this.previews=previews;}
    @Operation(parameters=@Parameter(name="expectedRecruitmentVersion",in=ParameterIn.QUERY,required=true,schema=@Schema(type="integer",format="int64",minimum="1")))
    @GetMapping public ApiResponse<MatchingPreview> read(Authentication auth,@PathVariable String team,@PathVariable String code,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        if(query.size()!=1 || !query.containsKey("expectedRecruitmentVersion") || query.get("expectedRecruitmentVersion").size()!=1 || !code.matches("[A-Za-z0-9_-]{1,40}"))throw invalid();
        return ApiResponse.of(previews.read(Long.parseLong(auth.getName()),id(team),id(query.getFirst("expectedRecruitmentVersion")),code));
    }
    private static long id(String value){try{if(value==null || !value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供唯一的expectedRecruitmentVersion及合法团队、岗位编号");}
}
