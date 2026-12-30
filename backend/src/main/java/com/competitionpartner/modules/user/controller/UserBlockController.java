package com.competitionpartner.modules.user.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.user.dto.UserBlockDtos.*;
import com.competitionpartner.modules.user.service.UserBlockService;
import io.swagger.v3.oas.annotations.Parameter;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/me/blocks")
public class UserBlockController {
    private final UserBlockService service;
    public UserBlockController(UserBlockService service){this.service=service;}
    @GetMapping public ApiResponse<Page> list(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,true,null);return ApiResponse.of(service.list(actor(auth),page,size));}
    @PutMapping("/{target}") public ApiResponse<State> put(Authentication auth,@PathVariable String target,@RequestBody(required=false) Map<String,Object> body,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false,body);return ApiResponse.of(service.put(actor(auth),id(target)));}
    @DeleteMapping("/{target}") public ApiResponse<State> remove(Authentication auth,@PathVariable String target,@RequestBody(required=false) Map<String,Object> body,
            @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query,false,body);return ApiResponse.of(service.remove(actor(auth),id(target)));}
    private static long actor(Authentication auth){return Long.parseLong(auth.getName());}
    private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){throw invalid();}}
    private static void check(MultiValueMap<String,String> query,boolean paged,Map<String,Object> body){
        if((body!=null && !body.isEmpty()) || query.entrySet().stream().anyMatch(e -> !paged || !java.util.Set.of("page","size").contains(e.getKey())
            || e.getValue().size()!=1 || e.getValue().stream().anyMatch(v -> v==null || v.isBlank())))throw invalid();
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号、正文或查询参数不正确");}
}
