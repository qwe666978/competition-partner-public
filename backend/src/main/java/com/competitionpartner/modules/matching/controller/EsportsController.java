package com.competitionpartner.modules.matching.controller;

import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.common.features.EsportsAvailability;
import static com.competitionpartner.modules.matching.dto.EsportsDtos.*;
import com.competitionpartner.modules.matching.service.*;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.service.TeamGameRegionDraftService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class EsportsController {
    private final EsportsCatalogService catalogs;
    private final EsportsProfileService profiles;
    private final EsportsPermissionService grants;
    private final TeamGameRegionDraftService teams;
    private final EsportsAvailability esports;
    public EsportsController(EsportsCatalogService catalogs,EsportsProfileService profiles,
            EsportsPermissionService grants,TeamGameRegionDraftService teams,EsportsAvailability esports) {
        this.catalogs=catalogs;this.profiles=profiles;this.grants=grants;this.teams=teams;this.esports=esports;
    }
    @ModelAttribute
    public void rejectUnexpectedParameters(jakarta.servlet.http.HttpServletRequest request) {
        if(!request.getParameterMap().isEmpty()) throw invalid();
    }
    private long actor(Authentication auth) {
        esports.requireEnabled();
        return Long.parseLong(auth.getName());
    }
    @GetMapping("/admin/matching-games/{game}/competition-options")
    public ApiResponse<Catalog> manage(Authentication auth,@PathVariable String game) {
        return ApiResponse.of(catalogs.read(actor(auth),id(game),true));
    }
    @PostMapping("/admin/matching-games/{game}/competition-options")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Option> create(Authentication auth,@PathVariable String game,@Valid @RequestBody CatalogInput body) {
        return ApiResponse.of(catalogs.create(actor(auth),id(game),body));
    }
    @PutMapping("/admin/matching-games/{game}/competition-options/{kind}/{item}")
    public ApiResponse<Option> change(Authentication auth,@PathVariable String game,@PathVariable Kind kind,
            @PathVariable String item,@Valid @RequestBody Change body) {
        return ApiResponse.of(catalogs.change(actor(auth),id(game),kind,id(item),body));
    }
    @GetMapping("/matching-games/{game}/competition-options")
    public ApiResponse<Catalog> catalog(Authentication auth,@PathVariable String game) {
        return ApiResponse.of(catalogs.read(actor(auth),id(game),false));
    }
    @GetMapping("/me/game-profiles")
    public ApiResponse<List<Profile>> list(Authentication auth) {
        return ApiResponse.of(profiles.list(actor(auth)));
    }
    @PutMapping("/me/game-profiles/{region}")
    public ApiResponse<Profile> save(Authentication auth,@PathVariable String region,@Valid @RequestBody ProfileInput body) {
        return ApiResponse.of(profiles.save(actor(auth),id(region),body));
    }
    @GetMapping("/me/game-permissions")
    public ApiResponse<Permissions> access(Authentication auth) {
        return ApiResponse.of(grants.read(actor(auth)));
    }
    @PutMapping("/me/game-permissions")
    public ApiResponse<Permissions> saveAccess(Authentication auth,@Valid @RequestBody GrantInput body) {
        return ApiResponse.of(grants.save(actor(auth),body));
    }
    @GetMapping("/me/teams/{team}/game-jobs")
    public ApiResponse<Draft> jobs(Authentication auth,@PathVariable String team) {
        return ApiResponse.of(teams.jobDraft(actor(auth),id(team)));
    }
    @PutMapping("/me/teams/{team}/game-jobs/{code}")
    public ApiResponse<TeamDtos.Receipt> job(Authentication auth,@PathVariable String team,@PathVariable String code,
            @RequestHeader("Idempotency-Key") String key,@Valid @RequestBody RequirementInput body) {
        return ApiResponse.of(teams.saveJob(actor(auth),id(team),key,code,body));
    }
}
