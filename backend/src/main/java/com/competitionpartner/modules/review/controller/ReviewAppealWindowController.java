package com.competitionpartner.modules.review.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.review.dto.ReviewAppealWindowView;
import com.competitionpartner.modules.review.service.ReviewDisclosureService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/me/teams/{team}/received-reviews/{author}/appeal-window")
public class ReviewAppealWindowController {
    private final ReviewDisclosureService service;
    public ReviewAppealWindowController(ReviewDisclosureService service){this.service=service;}
    @GetMapping public ApiResponse<ReviewAppealWindowView> read(Authentication auth,@PathVariable String team,@PathVariable String author,@RequestParam MultiValueMap<String,String> query){
        if(!query.isEmpty())throw invalid();
        return ApiResponse.of(service.window(Long.parseLong(auth.getName()),id(team),id(author)));
    }
    private static long id(String text){try{if(!text.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(text);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
