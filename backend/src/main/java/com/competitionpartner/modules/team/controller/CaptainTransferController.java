package com.competitionpartner.modules.team.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.CaptainTransferDtos.*;
import com.competitionpartner.modules.team.service.CaptainTransferService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/me")
public class CaptainTransferController {
 private final CaptainTransferService service;
 private final com.competitionpartner.modules.team.service.CaptainTransferAcceptanceService acceptance;
 public CaptainTransferController(CaptainTransferService service,com.competitionpartner.modules.team.service.CaptainTransferAcceptanceService acceptance){this.service=service;this.acceptance=acceptance;}
 @PostMapping("/captain-transfers/{id}/accept") public ApiResponse<AcceptedReceipt> accept(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Accept body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,false);return ApiResponse.of(acceptance.accept(actor(auth),id(id),key,body));}
 @PostMapping("/teams/{team}/captain-transfers") public ApiResponse<Receipt> create(Authentication auth,@PathVariable String team,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Create body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,false);return ApiResponse.of(service.create(actor(auth),id(team),key,body));}
 @GetMapping("/captain-transfers") public ApiResponse<Page> list(Authentication auth,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,true);return ApiResponse.of(service.list(actor(auth),page,size));}
 @GetMapping("/captain-transfers/{id}") public ApiResponse<Item> detail(Authentication auth,@PathVariable String id,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,false);return ApiResponse.of(service.detail(actor(auth),id(id)));}
 @PostMapping("/captain-transfers/{id}/withdraw") public ApiResponse<Receipt> withdraw(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Close body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,false);return ApiResponse.of(service.close(actor(auth),id(id),key,body,true));}
 @PostMapping("/captain-transfers/{id}/reject") public ApiResponse<Receipt> reject(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Close body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){query(query,false);return ApiResponse.of(service.close(actor(auth),id(id),key,body,false));}
 private static long actor(Authentication a){return Long.parseLong(a.getName());}
 private static long id(String v){try{if(!v.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(v);}catch(NumberFormatException e){throw invalid();}}
 private static void query(MultiValueMap<String,String> q,boolean paged){if(q.entrySet().stream().anyMatch(e->!paged || !java.util.Set.of("page","size").contains(e.getKey()) || e.getValue().size()!=1))throw invalid();}
 private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或查询参数不正确");}
}
