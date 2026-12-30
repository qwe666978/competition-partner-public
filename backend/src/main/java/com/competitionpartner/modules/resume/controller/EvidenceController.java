package com.competitionpartner.modules.resume.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.resume.dto.EvidenceDtos.*;
import com.competitionpartner.modules.resume.service.*;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
@RestController
@RequestMapping("/api/v1/me/experiences/{id}/revisions/{version}/evidence")
public class EvidenceController {
    private final EvidenceService service;
    public EvidenceController(EvidenceService service){this.service=service;}
    private static void check(HttpServletRequest request){if(request.getQueryString()!=null)throw EvidenceContent.invalid();}
    @GetMapping public ApiResponse<View> list(Authentication auth,@PathVariable String id,@PathVariable long version,HttpServletRequest request){check(request);return ApiResponse.of(service.list(Long.parseLong(auth.getName()),id,version));}
    @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Item> upload(Authentication auth,@PathVariable String id,@PathVariable long version,@RequestHeader(value="Idempotency-Key",required=false) String key,@RequestPart("metadata") Upload metadata,@RequestPart("file") MultipartFile file,HttpServletRequest request)throws Exception{
        check(request);var parts=request.getParts();
        if(parts.size()!=2||parts.stream().filter(p->p.getName().equals("file")).count()!=1||parts.stream().filter(p->p.getName().equals("metadata")).count()!=1)throw EvidenceContent.invalid();
        return ApiResponse.of(service.upload(Long.parseLong(auth.getName()),id,version,key,metadata,file));
    }
    @GetMapping("/{file}/download") public ResponseEntity<byte[]> download(Authentication auth,@PathVariable String id,@PathVariable long version,@PathVariable String file,HttpServletRequest request)throws IOException{
        check(request);var result=service.download(Long.parseLong(auth.getName()),id,version,file);
        String extension=switch(result.item().mediaType()){case "image/png"->"png";case "image/jpeg"->"jpg";default->"pdf";};
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Content-Disposition","attachment; filename=\"evidence-"+file+"."+extension+"\"").header("X-Content-Type-Options","nosniff").header("Content-Security-Policy","sandbox; default-src 'none'").contentType(MediaType.parseMediaType(result.item().mediaType())).body(result.bytes());
    }
}
