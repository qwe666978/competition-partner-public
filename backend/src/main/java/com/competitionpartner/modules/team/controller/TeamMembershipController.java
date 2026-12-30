package com.competitionpartner.modules.team.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.TeamMembershipDtos.*;
import com.competitionpartner.modules.team.service.TeamMembershipService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me")
public class TeamMembershipController {
    private final TeamMembershipService service;
    private final com.competitionpartner.modules.team.service.TeamMemberRemovalService removals;
    public TeamMembershipController(TeamMembershipService service, com.competitionpartner.modules.team.service.TeamMemberRemovalService removals) { this.service = service; this.removals=removals; }

    @PostMapping("/teams/{team}/memberships/{membership}/remove")
    public ApiResponse<Receipt> remove(Authentication auth, @PathVariable String team, @PathVariable String membership,
        @RequestHeader(value="Idempotency-Key",required=false) String key, @Valid @RequestBody Remove body,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        query(query,false);
        return ApiResponse.of(removals.remove(actor(auth),id(team),id(membership),key,body));
    }

    @GetMapping("/team-memberships")
    public ApiResponse<OwnPage> list(Authentication auth, @RequestParam(defaultValue="1") int page,
        @RequestParam(defaultValue="20") int size,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        query(query, true);
        return ApiResponse.of(service.list(actor(auth), page, size));
    }

    @GetMapping("/team-memberships/{id}")
    public ApiResponse<OwnItem> detail(Authentication auth, @PathVariable String id,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        query(query, false);
        return ApiResponse.of(service.detail(actor(auth), id(id)));
    }

    @GetMapping("/teams/{id}/members")
    public ApiResponse<Roster> roster(Authentication auth, @PathVariable String id,
        @RequestParam(defaultValue="1") int page, @RequestParam(defaultValue="20") int size,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        query(query, true);
        return ApiResponse.of(service.roster(actor(auth), id(id), page, size));
    }

    @PostMapping("/team-memberships/{id}/leave")
    public ApiResponse<Receipt> leave(Authentication auth, @PathVariable String id,
        @RequestHeader(value="Idempotency-Key",required=false) String key, @Valid @RequestBody Leave body,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        query(query, false);
        return ApiResponse.of(service.leave(actor(auth), id(id), key, body));
    }

    private static long actor(Authentication auth) { return Long.parseLong(auth.getName()); }
    private static long id(String value) {
        try {
            if (!value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(value);
        } catch (NumberFormatException e) { throw invalid(); }
    }
    private static void query(MultiValueMap<String,String> query, boolean paged) {
        if (query.entrySet().stream().anyMatch(e -> !paged || !java.util.Set.of("page","size").contains(e.getKey())
            || e.getValue().size() != 1)) throw invalid();
    }
    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "编号或查询参数不正确");
    }
}
