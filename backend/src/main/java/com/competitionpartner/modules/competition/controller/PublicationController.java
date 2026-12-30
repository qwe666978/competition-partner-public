package com.competitionpartner.modules.competition.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.competition.dto.PublicationDtos.*;
import com.competitionpartner.modules.competition.service.PublicationService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/competition-publication")
public class PublicationController {
    private final PublicationService service;
    public PublicationController(PublicationService service){this.service=service;}
    @GetMapping public ApiResponse<PublicationPage> list(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){return ApiResponse.of(service.list(actor(auth),page,size));}
    @GetMapping("/{id}") public ApiResponse<PublicationDetail> detail(Authentication auth,@PathVariable String id){return ApiResponse.of(service.detail(actor(auth),id(id)));}
    @PostMapping("/{id}/archive") public ApiResponse<PublicationReceipt> archive(Authentication auth,@PathVariable String id,@Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody PublicationAction request){return ApiResponse.of(service.change(actor(auth),id(id),"ARCHIVED",key,request));}
    @PostMapping("/{id}/release") public ApiResponse<PublicationReceipt> release(Authentication auth,@PathVariable String id,@Parameter(required=true) @RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody PublicationAction request){return ApiResponse.of(service.change(actor(auth),id(id),"RELEASED",key,request));}
    private static long actor(Authentication auth){return Long.parseLong(auth.getName());}
    private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号格式不正确");}}
}
