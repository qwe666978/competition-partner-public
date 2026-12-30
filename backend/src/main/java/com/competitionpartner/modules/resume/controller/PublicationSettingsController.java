package com.competitionpartner.modules.resume.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.resume.dto.PublicationSettingsDtos.*;
import com.competitionpartner.modules.resume.service.PublicationSettingsService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/me/experiences/{id}/publication-settings")
public class PublicationSettingsController {
 private final PublicationSettingsService service;

 public PublicationSettingsController(PublicationSettingsService service) {
  this.service=service;
 }

 private static void check(MultiValueMap<String,String> query) {
  if (!query.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");
 }

 @GetMapping
 public ApiResponse<Settings> read(Authentication actor, @PathVariable String id,
   @RequestParam MultiValueMap<String,String> query) {
  check(query);
  return ApiResponse.of(service.read(Long.parseLong(actor.getName()),id));
 }

 @PostMapping
 public ApiResponse<Receipt> save(Authentication actor, @PathVariable String id,
   @RequestHeader(value="Idempotency-Key",required=false) String key, @RequestBody Save input,
   @RequestParam MultiValueMap<String,String> query) {
  check(query);
  return ApiResponse.of(service.save(Long.parseLong(actor.getName()),id,key,input));
 }

 @GetMapping("/preview")
 public ApiResponse<Preview> preview(Authentication actor, @PathVariable String id,
   @RequestParam MultiValueMap<String,String> query) {
  check(query);
  return ApiResponse.of(service.preview(Long.parseLong(actor.getName()),id));
 }
}
