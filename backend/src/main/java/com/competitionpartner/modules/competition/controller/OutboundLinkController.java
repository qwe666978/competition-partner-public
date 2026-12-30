package com.competitionpartner.modules.competition.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.competition.dto.OutboundLinkDtos.Target;
import com.competitionpartner.modules.competition.service.OutboundLinkService;
import io.swagger.v3.oas.annotations.Parameter;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/competition-links")
public class OutboundLinkController {
    private final OutboundLinkService service;
    public OutboundLinkController(OutboundLinkService service) { this.service=service; }
    @GetMapping("/{id}")
    public ApiResponse<Target> target(@PathVariable String id,@Parameter(hidden=true) @RequestParam Map<String,String> query) {
        if (!query.isEmpty()) throw invalid();
        return ApiResponse.of(service.target(id(id)));
    }
    private static long id(String value) {
        try {
            if (!value.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(value);
        } catch (NumberFormatException e) { throw invalid(); }
    }
    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请使用已审链接编号，不接受额外跳转参数");
    }
}
