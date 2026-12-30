package com.competitionpartner.modules.team.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.PublicRecruitmentDtos.*;
import com.competitionpartner.modules.team.service.PublicRecruitmentService;
import com.competitionpartner.modules.team.service.RecruitmentSearch;
import io.swagger.v3.oas.annotations.Parameter;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class PublicRecruitmentController {
    private final PublicRecruitmentService service;
    public PublicRecruitmentController(PublicRecruitmentService service){this.service=service;}
    @GetMapping("/teams/active-competitions")
    public ApiResponse<List<ActiveCompetition>> activeCompetitions(@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query,false);
        return ApiResponse.of(service.activeCompetitions());
    }
    @GetMapping("/teams")
    public ApiResponse<Page> discover(@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
            @RequestParam(required=false) String categoryCode,
            @RequestParam(required=false) String vacancyOnly,
            @RequestParam(required=false) String skillId,
            @RequestParam(required=false) String positionQ,
            @RequestParam(required=false) String q,@RequestParam(required=false) String cooperationMode,@RequestParam(defaultValue="APPROVED_DESC") String sort,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query,true);return ApiResponse.of(service.discover(page,size,RecruitmentSearch.validate(q,cooperationMode,sort,positionQ,skillId,vacancyOnly,categoryCode)));
    }
    @GetMapping("/competitions/{scope}/teams")
    public ApiResponse<Page> list(@PathVariable String scope,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
            @RequestParam(required=false) String categoryCode,
            @RequestParam(required=false) String vacancyOnly,
            @RequestParam(required=false) String skillId,
            @RequestParam(required=false) String positionQ,
            @RequestParam(required=false) String q,@RequestParam(required=false) String cooperationMode,@RequestParam(defaultValue="APPROVED_DESC") String sort,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query,true);return ApiResponse.of(service.list(id(scope),page,size,RecruitmentSearch.validate(q,cooperationMode,sort,positionQ,skillId,vacancyOnly,categoryCode)));
    }
    @GetMapping("/teams/{id}")
    public ApiResponse<Detail> detail(@PathVariable String id,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        check(query,false);return ApiResponse.of(service.detail(id(id)));
    }
    private static long id(String value) {
        try {if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}
        catch(NumberFormatException cause){throw invalid();}
    }
    private static void check(MultiValueMap<String,String> query,boolean paged) {
        if(query.entrySet().stream().anyMatch(e -> !paged || !java.util.Set.of("page","size","q","positionQ","skillId","vacancyOnly","categoryCode","cooperationMode","sort").contains(e.getKey())
            || e.getValue().size()!=1 || e.getValue().stream().anyMatch(v -> v==null || v.isBlank())))throw invalid();
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
