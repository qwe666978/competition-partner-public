package com.competitionpartner.modules.user.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.*;
import com.competitionpartner.modules.user.service.PersonalSportLevelService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/sport-level-preferences")
public class PersonalSportLevelController {
    private final PersonalSportLevelService service;
    public PersonalSportLevelController(PersonalSportLevelService service) { this.service=service; }
    @GetMapping public ApiResponse<Page> list(Authentication auth, @RequestParam MultiValueMap<String,String> query) {
        if (query.keySet().stream().anyMatch(k->!k.equals("page")) || query.values().stream().anyMatch(v->v.size()!=1)) throw invalid();
        String page=query.getFirst("page");int number=1;
        if (page!=null) {
            try { if (!page.matches("[1-9][0-9]{0,9}")) throw new NumberFormatException(); number=Integer.parseInt(page); }
            catch (NumberFormatException e) { throw invalid(); }
        }
        return ApiResponse.of(service.list(Long.parseLong(auth.getName()),number));
    }
    @GetMapping("/{sport}") public ApiResponse<Preference> read(Authentication auth, @PathVariable String sport,
            @RequestParam MultiValueMap<String,String> query) {
        none(query); return ApiResponse.of(service.read(Long.parseLong(auth.getName()),id(sport)));
    }
    @GetMapping("/{sport}/available-scale") public ApiResponse<Available> available(Authentication auth,
            @PathVariable String sport, @RequestParam MultiValueMap<String,String> query) {
        none(query); return ApiResponse.of(service.available(Long.parseLong(auth.getName()),id(sport)));
    }
    @PutMapping("/{sport}") public ApiResponse<Preference> save(Authentication auth, @PathVariable String sport,
            @Valid @RequestBody Update input, @RequestParam MultiValueMap<String,String> query) {
        none(query); return ApiResponse.of(service.save(Long.parseLong(auth.getName()),id(sport),input));
    }
    private static long id(String value) {
        try { if (!value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException(); return Long.parseLong(value); }
        catch (NumberFormatException e) { throw invalid(); }
    }
    private static void none(MultiValueMap<String,String> query) { if (!query.isEmpty()) throw invalid(); }
    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","路径或查询参数不正确"); }
}
