package com.competitionpartner.modules.competition.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.competition.dto.DiscoveryDtos.*;
import com.competitionpartner.modules.competition.service.CompetitionFavoriteService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/competition-favorites")
public class CompetitionFavoriteController {
    private final CompetitionFavoriteService service;
    public CompetitionFavoriteController(CompetitionFavoriteService service) { this.service=service; }
    @GetMapping public ApiResponse<FavoritePage> list(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size) {
        return ApiResponse.of(service.list(actor(auth),page,size));
    }
    @GetMapping("/{id}") public ApiResponse<FavoriteState> state(Authentication auth,@PathVariable String id) {
        return ApiResponse.of(service.state(actor(auth),id(id)));
    }
    @PutMapping("/{id}") public ApiResponse<FavoriteState> add(Authentication auth,@PathVariable String id,@RequestBody(required=false) String body) {
        empty(body);
        return ApiResponse.of(service.add(actor(auth),id(id)));
    }
    @DeleteMapping("/{id}") public ApiResponse<FavoriteState> remove(Authentication auth,@PathVariable String id,@RequestBody(required=false) String body) {
        empty(body);
        return ApiResponse.of(service.remove(actor(auth),id(id)));
    }
    private static long actor(Authentication auth) { return Long.parseLong(auth.getName()); }
    private static void empty(String body) {
        if (body!=null && !body.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","该操作不接受请求正文");
    }
    private static long id(String value) {
        try {
            if (!value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(value);
        } catch (NumberFormatException e) { throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","赛事编号格式不正确"); }
    }
}
