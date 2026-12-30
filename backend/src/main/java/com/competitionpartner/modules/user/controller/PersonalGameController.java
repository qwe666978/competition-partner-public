package com.competitionpartner.modules.user.controller;
import com.competitionpartner.common.*;
import com.competitionpartner.modules.user.dto.PersonalGameDtos.*;
import com.competitionpartner.modules.user.service.PersonalGameService;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/v1/me/game-preference")
public class PersonalGameController {
 private final PersonalGameService service;
 public PersonalGameController(PersonalGameService service){this.service=service;}
 @GetMapping public ApiResponse<Preference> read(Authentication auth,@RequestParam MultiValueMap<String,String> query){none(query);return ApiResponse.of(service.read(Long.parseLong(auth.getName())));}
 @PutMapping public ApiResponse<Preference> save(Authentication auth,@Valid @RequestBody Update input,@RequestParam MultiValueMap<String,String> query){none(query);return ApiResponse.of(service.save(Long.parseLong(auth.getName()),input));}
 private static void none(MultiValueMap<String,String> query){if(!query.isEmpty())throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST,"INVALID_REQUEST","此接口不接受查询参数");}
}
