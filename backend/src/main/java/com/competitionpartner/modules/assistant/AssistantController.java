package com.competitionpartner.modules.assistant;

import com.competitionpartner.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import com.competitionpartner.modules.auth.config.SessionPolicy;
import com.competitionpartner.modules.auth.service.AccountPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import static com.competitionpartner.modules.assistant.AssistantDtos.*;

@RestController
@RequestMapping("/api/v1/assistant")
public class AssistantController {
    private final AssistantService service;
    private final SessionPolicy policy;
    public AssistantController(AssistantService service,SessionPolicy policy){this.service=service;this.policy=policy;}
    @GetMapping("/status") public ApiResponse<Status> status(Authentication auth){return ApiResponse.of(service.status(Long.parseLong(auth.getName())));}
    @PostMapping("/messages") public ApiResponse<Answer> ask(Authentication auth,@Valid @RequestBody Message input,HttpServletRequest request){
        var session=request.getSession(false);
        if(!(auth.getPrincipal() instanceof AccountPrincipal principal) || service.adult(Long.parseLong(auth.getName()))!=principal.getSecurityVersion())
            throw AssistantLedger.error(org.springframework.http.HttpStatus.FORBIDDEN,"ASSISTANT_CONTEXT_CHANGED","登录状态已变化，请重新登录");
        return ApiResponse.of(service.ask(Long.parseLong(auth.getName()),input,()->{
            try{return session!=null && !policy.expired(session) && session.getAttribute("SPRING_SECURITY_CONTEXT") instanceof SecurityContext context && context.getAuthentication()==auth;}
            catch(IllegalStateException e){return false;}
        }));
    }
}
