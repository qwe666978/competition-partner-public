package com.competitionpartner.modules.resume.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.resume.dto.EvidenceAccessDtos.*;
import com.competitionpartner.modules.resume.service.EvidenceAccessService;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/admin/evidence-review-tasks")
public class EvidenceAccessController {
 private final EvidenceAccessService service;public EvidenceAccessController(EvidenceAccessService service){this.service=service;}
 private static long actor(Authentication a){return Long.parseLong(a.getName());}
 private static void check(MultiValueMap<String,String> q,Set<String> allowed){if(q.entrySet().stream().anyMatch(e->!allowed.contains(e.getKey())||e.getValue().size()!=1))throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请求参数不正确");}
 @GetMapping public ApiResponse<Page> list(Authentication a,@RequestParam(defaultValue="UNCLAIMED") String scope,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size,@RequestParam MultiValueMap<String,String> q){check(q,Set.of("scope","page","size"));return ApiResponse.of(service.list(actor(a),scope,page,size));}
 @PostMapping("/{id}/claim") public ApiResponse<Receipt> claim(Authentication a,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Claim input,@RequestParam MultiValueMap<String,String> q){check(q,Set.of());return ApiResponse.of(service.claim(actor(a),id,key,input));}
 @GetMapping("/{id}") public ApiResponse<Detail> read(Authentication a,@PathVariable String id,@RequestParam MultiValueMap<String,String> q){check(q,Set.of());return ApiResponse.of(service.read(actor(a),id));}
 @GetMapping("/{id}/files/{file}/download") public ResponseEntity<byte[]> download(Authentication a,@PathVariable String id,@PathVariable String file,@RequestParam MultiValueMap<String,String> q)throws IOException{
  check(q,Set.of());var r=service.download(actor(a),id,file);String ext=switch(r.mediaType()){case "image/png"->"png";case "image/jpeg"->"jpg";default->"pdf";};
  return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Content-Disposition","attachment; filename=\"evidence-"+file+"."+ext+"\"").header("X-Content-Type-Options","nosniff").header("Content-Security-Policy","sandbox; default-src 'none'").contentType(MediaType.parseMediaType(r.mediaType())).body(r.bytes());
 }
}
