package com.competitionpartner.modules.competition.controller;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.common.ApiResponse;
import com.competitionpartner.modules.competition.dto.CompetitionDraftDtos.*;
import com.competitionpartner.modules.competition.service.CompetitionDraftService;
import com.competitionpartner.modules.competition.service.PublicationService;
import com.competitionpartner.modules.competition.dto.PublicationDtos.PublicationHistoryPage;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.util.MultiValueMap;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class CompetitionDraftController {
    private final CompetitionDraftService drafts;
    private final PublicationService publications;
    public CompetitionDraftController(CompetitionDraftService drafts,PublicationService publications) { this.drafts=drafts;this.publications=publications; }
    @GetMapping("/me/competition-drafts/{id}/publication-history")
    public ApiResponse<PublicationHistoryPage> publicationHistory(Authentication authentication,@PathVariable String id,
        @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
        @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        if(query.entrySet().stream().anyMatch(e -> !java.util.Set.of("page","size").contains(e.getKey()) || e.getValue().size()!=1))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","查询仅支持单值page和size");
        return ApiResponse.of(publications.ownerHistory(owner(authentication),id(id),page,size));
    }
    @GetMapping("/competition-categories")
    public ApiResponse<List<Category>> categories() { return ApiResponse.of(drafts.categories()); }
    @GetMapping("/me/competition-drafts")
    public ApiResponse<Page> list(Authentication authentication,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) {
        return ApiResponse.of(drafts.list(owner(authentication),page,size));
    }
    @PostMapping("/me/competition-drafts") @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Draft> create(Authentication authentication,@Valid @RequestBody CreateRequest request) {
        return ApiResponse.of(drafts.create(owner(authentication),request));
    }
    @GetMapping("/me/competition-drafts/{id}")
    public ApiResponse<Draft> read(Authentication authentication,@PathVariable String id) {
        return ApiResponse.of(drafts.read(owner(authentication),id(id)));
    }
    @PutMapping("/me/competition-drafts/{id}")
    public ApiResponse<Draft> update(Authentication authentication,@PathVariable String id,@Valid @RequestBody UpdateRequest request) {
        return ApiResponse.of(drafts.update(owner(authentication),id(id),request));
    }
    private static long owner(Authentication authentication) { return Long.parseLong(authentication.getName()); }
    private static long id(String value) {
        try {
            if (!value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(value);
        } catch (NumberFormatException e) { throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","草稿编号格式不正确"); }
    }
}
