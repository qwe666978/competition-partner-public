package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.ResumeVerificationDtos.*;
import com.competitionpartner.modules.resume.mapper.ResumeVerificationMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ResumeVerificationService {
    private final ExperienceService experiences;
    private final UserBlockMapper users;
    private final ResumeVerificationMapper verifications;
    private final Clock clock;
    public ResumeVerificationService(ExperienceService experiences,UserBlockMapper users,ResumeVerificationMapper verifications,Clock clock) {
        this.experiences=experiences;this.users=users;this.verifications=verifications;this.clock=clock;
    }
    public static void validate(Save input,String key) {
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<0 || input.expectedVersion()>=9007199254740991L
            || input.expectedContentVersion()==null || input.expectedContentVersion()<1 || input.expectedContentVersion()>9007199254740991L
            || input.enabled()==null || input.consentAccepted()==null || !"RESUME_VERIFICATION_V1".equals(input.policyVersion())
            || (input.enabled() && !input.consentAccepted()) || key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))
            throw new ApiException(HttpStatus.BAD_REQUEST,"RESUME_VERIFICATION_INVALID","请核对核验摘要授权版本、策略和明确确认");
    }
    public View read(long actor,String id) {
        var user=active(actor);
        var current=experiences.read(actor,id);
        var s=verifications.read(id);
        if(s==null) return new View(0,null,false,"DISABLED",null);
        String state;
        Summary summary=null;
        if(!s.enabled()) state="DISABLED";
        else if(s.contentVersion()!=current.version()) state="STALE";
        else if(!"ADULT".equals(user.ageBand())) state="AGE_RESTRICTED";
        else {summary=verifications.eligible(actor,id,current.version(),s.requestId());state=summary==null?"REVIEW_UNAVAILABLE":"READY";}
        return new View(s.version(),s.contentVersion(),s.enabled(),state,summary);
    }
    public Receipt save(long actor,String id,String key,Save input) {
        experiences.read(actor,id);
        validate(input,key);
        var user=active(actor);
        String hash=PrivateEvidenceStore.digest((input.expectedVersion()+":"+input.expectedContentVersion()+":"+input.enabled()+":"+input.policyVersion()+":"+input.consentAccepted()).getBytes(StandardCharsets.UTF_8));
        var command=verifications.command(id,key);
        if(command!=null) {
            if(!hash.equals(command.requestHash())) throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于其他核验摘要授权");
            return new Receipt(command.version(),command.contentVersion(),command.enabled(),command.recordedAt());
        }
        if(input.enabled() && !"ADULT".equals(user.ageBand())) throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","仅有效成年账号可开启核验摘要公开授权，仍可关闭");
        var current=experiences.read(actor,id);
        var before=verifications.read(id);
        if((before==null?0:before.version())!=input.expectedVersion() || current.version()!=input.expectedContentVersion())
            throw new ApiException(HttpStatus.CONFLICT,"RESUME_VERIFICATION_CHANGED","经历或核验摘要设置已变化，请重新读取");
        String request=input.enabled()?verifications.approved(actor,id,current.version()):null;
        if(input.enabled() && request==null)
            throw new ApiException(HttpStatus.CONFLICT,"RESUME_VERIFICATION_UNAVAILABLE","当前版本没有可公开的整条经历的有效通过结论");
        var next=new ResumeVerificationMapper.Stored(input.expectedVersion()+1,current.version(),input.enabled(),clock.instant().truncatedTo(ChronoUnit.MICROS),request);
        verifications.save(actor,id,next);verifications.remember(id,key,hash,next,input.consentAccepted());
        return new Receipt(next.version(),next.contentVersion(),next.enabled(),next.recordedAt());
    }
    private UserBlockMapper.LockedUser active(long actor) {
        var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status())) throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        return user;
    }
}
