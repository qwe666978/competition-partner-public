package com.competitionpartner.modules.matching.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.matching.dto.SportVenueDtos.*;
import com.competitionpartner.modules.matching.service.SportVenueService;
import jakarta.validation.Valid;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
public class SportVenueController {
    private final SportVenueService service;
    public SportVenueController(SportVenueService service) { this.service = service; }
    private record Query(int page, int size, String keyword) {}

    @GetMapping("/api/v1/matching-cities/{city}/venues")
    public ApiResponse<PublicPage> list(@PathVariable String city,
                                       @RequestParam MultiValueMap<String, String> query) {
        var q = query(query);
        return ApiResponse.of(service.list(id(city), q.page(), q.size(), q.keyword()));
    }

    @GetMapping("/api/v1/admin/matching-cities/{city}/venues")
    public ApiResponse<AdminPage> adminList(Authentication auth, @PathVariable String city,
                                          @RequestParam MultiValueMap<String, String> query) {
        var q = query(query);
        return ApiResponse.of(service.adminList(actor(auth), id(city), q.page(), q.size(), q.keyword()));
    }

    @PostMapping("/api/v1/admin/matching-cities/{city}/venues")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AdminVenue> create(Authentication auth, @PathVariable String city,
            @Valid @RequestBody Create input, @RequestParam MultiValueMap<String, String> query) {
        none(query);
        return ApiResponse.of(service.create(actor(auth), id(city), input));
    }

    @PutMapping("/api/v1/admin/matching-cities/{city}/venues/{venue}/name")
    public ApiResponse<AdminVenue> rename(Authentication auth, @PathVariable String city,
            @PathVariable String venue, @Valid @RequestBody NameUpdate input,
            @RequestParam MultiValueMap<String, String> query) {
        none(query);
        return ApiResponse.of(service.rename(actor(auth), id(city), id(venue), input));
    }

    @PutMapping("/api/v1/admin/matching-cities/{city}/venues/{venue}/state")
    public ApiResponse<AdminVenue> state(Authentication auth, @PathVariable String city,
            @PathVariable String venue, @Valid @RequestBody StateUpdate input,
            @RequestParam MultiValueMap<String, String> query) {
        none(query);
        return ApiResponse.of(service.state(actor(auth), id(city), id(venue), input));
    }

    private static long actor(Authentication auth) { return Long.parseLong(auth.getName()); }
    private static long id(String value) {
        try {
            if (!value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(value);
        } catch (NumberFormatException e) { throw invalid(); }
    }
    private static void none(MultiValueMap<String, String> query) { if (!query.isEmpty()) throw invalid(); }
    private static Query query(MultiValueMap<String, String> query) {
        if (query.keySet().stream().anyMatch(k -> !Set.of("page", "size", "keyword").contains(k))
                || query.values().stream().anyMatch(v -> v.size() != 1)) throw invalid();
        return new Query(integer(query.getFirst("page"), 1), integer(query.getFirst("size"), 20),
                query.getFirst("keyword") == null ? "" : query.getFirst("keyword"));
    }
    private static int integer(String value, int fallback) {
        if (value == null) return fallback;
        try {
            if (!value.matches("[1-9][0-9]{0,9}")) throw new NumberFormatException();
            return Integer.parseInt(value);
        } catch (NumberFormatException e) { throw invalid(); }
    }
    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "路径或查询参数不正确");
    }
}
