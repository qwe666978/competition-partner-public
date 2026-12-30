package com.competitionpartner.modules.resume.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.resume.dto.PublicResumeDtos.*;
import com.competitionpartner.modules.resume.service.PublicResumeService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class PublicResumeController {
    private final PublicResumeService service;
    public PublicResumeController(PublicResumeService service) { this.service=service; }
    private static void noQuery(MultiValueMap<String,String> query) {
        if(!query.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");
    }
    @GetMapping("/me/resume-publication")
    public ApiResponse<Profile> profile(Authentication actor,@RequestParam MultiValueMap<String,String> query) {
        noQuery(query); return ApiResponse.of(service.profile(Long.parseLong(actor.getName())));
    }
    @PostMapping("/me/resume-publication")
    public ApiResponse<ProfileReceipt> saveProfile(Authentication actor,@RequestParam MultiValueMap<String,String> query,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody SaveProfile input) {
        noQuery(query); return ApiResponse.of(service.saveProfile(Long.parseLong(actor.getName()),key,input));
    }
    @GetMapping("/me/experiences/{id}/publication")
    public ApiResponse<Entry> entry(Authentication actor,@PathVariable String id,@RequestParam MultiValueMap<String,String> query) {
        noQuery(query); return ApiResponse.of(service.entry(Long.parseLong(actor.getName()),id));
    }
    @PostMapping("/me/experiences/{id}/publication")
    public ApiResponse<EntryReceipt> publish(Authentication actor,@PathVariable String id,@RequestParam MultiValueMap<String,String> query,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Publish input) {
        noQuery(query); return ApiResponse.of(service.publish(Long.parseLong(actor.getName()),id,key,input));
    }
    @PostMapping("/me/experiences/{id}/publication/withdraw")
    public ApiResponse<EntryReceipt> withdraw(Authentication actor,@PathVariable String id,@RequestParam MultiValueMap<String,String> query,
            @RequestHeader(value="Idempotency-Key",required=false) String key,@RequestBody Withdraw input) {
        noQuery(query); return ApiResponse.of(service.withdraw(Long.parseLong(actor.getName()),id,key,input));
    }
    @GetMapping("/resumes/{publicId}")
    public ApiResponse<Page> publicPage(@PathVariable String publicId,@RequestParam MultiValueMap<String,String> query) {
        if(query.keySet().stream().anyMatch(k -> !k.equals("page") && !k.equals("size"))
            || query.values().stream().anyMatch(v -> v.size()!=1)) throw invalidPage();
        return ApiResponse.of(service.publicPage(publicId,number(query.getFirst("page"),1),number(query.getFirst("size"),20)));
    }
    private static int number(String value,int fallback) {
        if(value==null) return fallback;
        if(!value.matches("[1-9][0-9]{0,6}")) throw invalidPage();
        try { return Integer.parseInt(value); } catch(NumberFormatException e) { throw invalidPage(); }
    }
    private static ApiException invalidPage() { return new ApiException(HttpStatus.BAD_REQUEST,"PUBLIC_RESUME_INVALID","请核对分页参数"); }
}
