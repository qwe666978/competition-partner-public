package com.competitionpartner.modules.matching.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.matching.dto.CityCatalogDtos.*;
import com.competitionpartner.modules.matching.service.CityCatalogService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
public class CityCatalogController {
    private final CityCatalogService service;
    public CityCatalogController(CityCatalogService service){this.service=service;}
    private record Query(int page,int size,String keyword) {}
    @GetMapping("/api/v1/matching-cities") public ApiResponse<PublicPage> list(@RequestParam MultiValueMap<String,String> query){var q=query(query);return ApiResponse.of(service.list(q.page(),q.size(),q.keyword()));}
    @GetMapping("/api/v1/admin/matching-cities") public ApiResponse<AdminPage> adminList(Authentication auth,@RequestParam MultiValueMap<String,String> query){var q=query(query);return ApiResponse.of(service.adminList(actor(auth),q.page(),q.size(),q.keyword()));}
    @PostMapping("/api/v1/admin/matching-cities") @ResponseStatus(HttpStatus.CREATED) public ApiResponse<AdminCity> create(Authentication auth,@Valid @RequestBody Create input,@RequestParam MultiValueMap<String,String> query){none(query);return ApiResponse.of(service.create(actor(auth),input));}
    @PutMapping("/api/v1/admin/matching-cities/{id}/state") public ApiResponse<AdminCity> state(Authentication auth,@PathVariable String id,@Valid @RequestBody StateUpdate input,@RequestParam MultiValueMap<String,String> query){none(query);try{if(!id.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return ApiResponse.of(service.state(actor(auth),Long.parseLong(id),input));}catch(NumberFormatException e){throw invalid();}}
    private static long actor(Authentication a){return Long.parseLong(a.getName());}
    private static void none(MultiValueMap<String,String> q){if(!q.isEmpty())throw invalid();}
    private static Query query(MultiValueMap<String,String> q){if(q.keySet().stream().anyMatch(k->!java.util.Set.of("page","size","keyword").contains(k)) || q.values().stream().anyMatch(v->v.size()!=1))throw invalid();return new Query(integer(q.getFirst("page"),1),integer(q.getFirst("size"),20),q.getFirst("keyword")==null?"":q.getFirst("keyword"));}
    private static int integer(String s,int fallback){if(s==null)return fallback;try{if(!s.matches("[1-9][0-9]{0,9}"))throw new NumberFormatException();return Integer.parseInt(s);}catch(NumberFormatException e){throw invalid();}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","路径或查询参数不正确");}
}
