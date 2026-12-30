package com.competitionpartner.modules.team.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.team.dto.RecruitmentDtos.*;
import com.competitionpartner.modules.team.dto.TeamDtos;
import com.competitionpartner.modules.team.service.RecruitmentService;
import com.competitionpartner.modules.team.service.RecruitmentPreviewService;
import com.competitionpartner.modules.team.service.RecruitmentRevisionService;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/me/teams/{id}/recruitment-draft")
public class RecruitmentController {
 private final RecruitmentService service;
 private final RecruitmentRevisionService revisions;
 private final RecruitmentPreviewService preview;
 public RecruitmentController(RecruitmentService service,RecruitmentRevisionService revisions,RecruitmentPreviewService preview){
  this.service=service;this.revisions=revisions;this.preview=preview;
 }
 @GetMapping("/preview")
 public ApiResponse<RecruitmentPreviewService.Preview> preview(Authentication auth, @PathVariable String id,
     @Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){
  check(query);
  return ApiResponse.of(preview.read(Long.parseLong(auth.getName()), id(id)));
 }
 @PostMapping("/revise") public ApiResponse<RevisionReceipt> revise(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Revise body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(revisions.begin(Long.parseLong(auth.getName()),id(id),key,body));}
 @GetMapping public ApiResponse<Draft> read(Authentication auth,@PathVariable String id,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.read(Long.parseLong(auth.getName()),id(id)));}
 @PutMapping public ApiResponse<TeamDtos.Receipt> save(Authentication auth,@PathVariable String id,@RequestHeader(value="Idempotency-Key",required=false) String key,@Valid @RequestBody Save body,@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query){check(query);return ApiResponse.of(service.save(Long.parseLong(auth.getName()),id(id),key,body));}
 private static void check(MultiValueMap<String,String> query){if(!query.isEmpty())invalid();}
 private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException e){invalid();return 0;}}
 private static void invalid(){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","编号或参数不正确");}
}
