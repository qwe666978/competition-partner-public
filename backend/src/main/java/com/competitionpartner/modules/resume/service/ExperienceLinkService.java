package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.Create;
import com.competitionpartner.modules.resume.dto.ExperienceLinkDtos.*;
import com.competitionpartner.modules.resume.mapper.ExperienceMapper;
import com.competitionpartner.modules.resume.mapper.ExperienceAwardMapper;
import com.competitionpartner.modules.resume.mapper.ExperienceLinkMapper;
import com.competitionpartner.modules.resume.mapper.ExperienceEventMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ExperienceLinkService {
    private final ExperienceService experiences;
    private final ExperienceMapper versions;
    private final ExperienceLinkMapper links;
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final Clock clock;
    private final ExperienceAwardMapper awards;
    private final ExperienceEventMapper events;
    public ExperienceLinkService(ExperienceService experiences,ExperienceMapper versions,ExperienceLinkMapper links,AccountService accounts,UserBlockMapper users,Clock clock,ExperienceEventMapper events,ExperienceAwardMapper awards){this.awards=awards;this.experiences=experiences;this.versions=versions;this.links=links;this.accounts=accounts;this.users=users;this.clock=clock;this.events=events;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Candidates candidates(long actor,String id,int page,int size){
        var item=experiences.read(actor,id);if(page<1 || page>1000000 || size<1 || size>50)throw invalid();
        return new Candidates(links.candidates(actor,item.categoryCode(),size,(long)(page-1)*size),links.count(actor,item.categoryCode()),page,size);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public View read(long actor,String id,Long version){
        var current=experiences.read(actor,id);long selected=version==null?current.version():version;
        if(selected<1 || selected>9007199254740991L)throw invalid();
        if(versions.readVersion(actor,id,selected)==null)throw missing();
        return new View(id,selected,links.read(id,selected));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public View change(long actor,String id,String key,Change input){
        accounts.me(actor);var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        var before=experiences.read(actor,id);validate(input,key);
        String hash=digest("TEAM_LINK:"+input.expectedVersion()+":"+input.action()+":"+input.membershipId());
        var receipt=versions.revisionReceipt(id,key);
        if(receipt!=null){if(!receipt.requestHash().equals(hash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同请求");return new View(id,receipt.revisionNo(),links.read(id,receipt.revisionNo()));}
        if(before.version()!=input.expectedVersion() || before.version()>=9007199254740991L)throw changed();
        var old=links.read(id,before.version());Candidate selected=null;
        if("LINK".equals(input.action())){
            if(events.read(id,before.version())!=null)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_ASSOCIATION_CONFLICT","请先明确解除独立赛事关联，再切换为团队关联");
            selected=links.candidate(actor,Long.parseLong(input.membershipId()));if(selected==null)throw missing();
            if(!before.categoryCode().equals(selected.categoryCode()))throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_LINK_DOMAIN_MISMATCH","经历领域与团队关联来源不一致，请先核对");
            if(old!=null && old.membershipId().equals(selected.membershipId()))throw unchanged();
        }else if(old==null)throw unchanged();
        long next=before.version()+1;var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        versions.append(id,next,new Create(before.title(),before.categoryCode(),before.roleText(),before.resultText(),before.startDate(),before.endDate()),now);
        awards.copy(id,before.version(),next);
        if(selected!=null)links.insert(actor,id,next,selected,now);
        if(versions.advance(actor,id,before.version())!=1)throw changed();
        versions.saveRevisionReceipt(id,key,hash,next);
        return new View(id,next,links.read(id,next));
    }
    public static void validate(Change input,String key){
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}") || input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.expectedVersion()>9007199254740991L)throw invalid();
        if("UNLINK".equals(input.action())){if(input.membershipId()!=null)throw invalid();return;}
        if(!"LINK".equals(input.action()) || input.membershipId()==null || !input.membershipId().matches("[1-9][0-9]{0,18}"))throw invalid();
        try{Long.parseLong(input.membershipId());}catch(NumberFormatException e){throw invalid();}
    }
    private static String digest(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"EXPERIENCE_LINK_INVALID","请完整提交版本、明确关联或解除操作及本人成员关系编号");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"EXPERIENCE_LINK_NOT_FOUND","未找到可访问的关联来源");}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_CHANGED","经历版本已变化，请重新读取后核对");}
    private static ApiException unchanged(){return new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_LINK_UNCHANGED","当前关联未变化，无需重复生成版本");}
}
