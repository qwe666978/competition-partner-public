package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.ResumeSourceDtos.*;
import com.competitionpartner.modules.resume.mapper.ResumeSourceMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ResumeSourceService {
    private final ExperienceService experiences;
    private final UserBlockMapper users;
    private final ResumeSourceMapper sources;
    private final Clock clock;
    public ResumeSourceService(ExperienceService experiences,UserBlockMapper users,ResumeSourceMapper sources,Clock clock) {
        this.experiences=experiences;this.users=users;this.sources=sources;this.clock=clock;
    }
    public static void validate(Save input,String key) {
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<0 || input.expectedVersion()>=9007199254740991L
            || input.expectedContentVersion()==null || input.expectedContentVersion()<1 || input.expectedContentVersion()>9007199254740991L
            || input.enabled()==null || input.consentAccepted()==null || !"RESUME_SOURCE_V1".equals(input.policyVersion())
            || (input.enabled() && !input.consentAccepted()) || key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))
            throw new ApiException(HttpStatus.BAD_REQUEST,"RESUME_SOURCE_INVALID","请核对来源授权版本、策略和明确确认");
    }
    public View read(long actor,String id) {
        var user=active(actor);
        var current=experiences.read(actor,id);
        var s=sources.read(id);
        if(s==null) return new View(0,null,false,"DISABLED",null);
        String state;
        Summary summary=null;
        if(!s.enabled()) state="DISABLED";
        else if(s.contentVersion()!=current.version()) state="STALE";
        else if(!"ADULT".equals(user.ageBand())) state="AGE_RESTRICTED";
        else {summary=sources.eligible(actor,id,current.version());state=summary==null?"SOURCE_UNAVAILABLE":"READY";}
        return new View(s.version(),s.contentVersion(),s.enabled(),state,summary);
    }
    public Receipt save(long actor,String id,String key,Save input) {
        experiences.read(actor,id);
        validate(input,key);
        var user=active(actor);
        String hash=PrivateEvidenceStore.digest((input.expectedVersion()+":"+input.expectedContentVersion()+":"+input.enabled()+":"+input.policyVersion()+":"+input.consentAccepted()).getBytes(StandardCharsets.UTF_8));
        var command=sources.command(id,key);
        if(command!=null) {
            if(!hash.equals(command.requestHash())) throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于其他来源授权");
            return new Receipt(command.version(),command.contentVersion(),command.enabled(),command.recordedAt());
        }
        if(input.enabled() && !"ADULT".equals(user.ageBand())) throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","仅有效成年账号可开启来源公开授权，仍可关闭");
        var current=experiences.read(actor,id);
        var before=sources.read(id);
        if((before==null?0:before.version())!=input.expectedVersion() || current.version()!=input.expectedContentVersion())
            throw new ApiException(HttpStatus.CONFLICT,"RESUME_SOURCE_CHANGED","经历或来源设置已变化，请重新读取");
        if(input.enabled() && sources.eligible(actor,id,current.version())==null)
            throw new ApiException(HttpStatus.CONFLICT,"RESUME_SOURCE_UNAVAILABLE","当前版本没有可公开的有效站内来源");
        var next=new ResumeSourceMapper.Stored(input.expectedVersion()+1,current.version(),input.enabled(),clock.instant().truncatedTo(ChronoUnit.MICROS));
        sources.save(actor,id,next);sources.remember(id,key,hash,next,input.consentAccepted());
        return new Receipt(next.version(),next.contentVersion(),next.enabled(),next.recordedAt());
    }
    private UserBlockMapper.LockedUser active(long actor) {
        var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status())) throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        return user;
    }
}
