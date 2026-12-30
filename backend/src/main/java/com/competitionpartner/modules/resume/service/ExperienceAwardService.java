package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.ExperienceAwardDtos.*;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.Create;
import com.competitionpartner.modules.resume.mapper.*;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ExperienceAwardService {
    private final ExperienceService experiences;
    private final ExperienceMapper versions;
    private final ExperienceAwardMapper awards;
    private final ExperienceLinkMapper teams;
    private final ExperienceEventMapper events;
    private final UserBlockMapper users;
    private final AccountService accounts;
    private final Clock clock;
    private final int limit;
    public ExperienceAwardService(ExperienceService experiences,ExperienceMapper versions,ExperienceAwardMapper awards,ExperienceLinkMapper teams,ExperienceEventMapper events,UserBlockMapper users,AccountService accounts,Clock clock,@Value("${app.experiences.awards-per-revision:20}") int limit){
        if(limit<1||limit>100)throw new IllegalArgumentException("Award limit must be 1..100");
        this.experiences=experiences;this.versions=versions;this.awards=awards;this.teams=teams;this.events=events;this.users=users;this.accounts=accounts;this.clock=clock;this.limit=limit;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public View read(long actor,String id,Long version){
        var own=experiences.read(actor,id);long selected=version==null?own.version():version;
        if(selected<1||selected>9007199254740991L)throw invalid();
        if(versions.readVersion(actor,id,selected)==null)throw new ApiException(HttpStatus.NOT_FOUND,"EXPERIENCE_NOT_FOUND","未找到可访问的经历版本");
        return new View(id,selected,awards.read(id,selected));
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public View add(long actor,String id,String key,Add input){
        experiences.read(actor,id);var content=normalize(input,key);
        var user=users.lockUser(actor);accounts.me(actor);
        if(user==null||!"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        var before=experiences.read(actor,id);String hash=hash(content);
        var receipt=versions.revisionReceipt(id,key);
        if(receipt!=null){
            if(!receipt.requestHash().equals(hash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同请求");
            return new View(id,receipt.revisionNo(),awards.read(id,receipt.revisionNo()));
        }
        if(before.version()!=content.expectedVersion()||before.version()>=9007199254740991L)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_CHANGED","经历版本已变化，请重新读取后核对");
        if(awards.read(id,before.version()).size()>=limit)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_AWARD_LIMIT","本条经历的奖项已达当前配置上限");
        if(teams.read(id,before.version())!=null&&events.read(id,before.version())!=null)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_ASSOCIATION_CONFLICT","关联状态不一致，请先核对");
        long next=before.version()+1;var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        versions.append(id,next,new Create(before.title(),before.categoryCode(),before.roleText(),before.resultText(),before.startDate(),before.endDate()),now);
        teams.copy(id,before.version(),next);events.copy(id,before.version(),next);awards.copy(id,before.version(),next);
        awards.insert(actor,id,next,UUID.randomUUID().toString(),content,now);
        if(versions.advance(actor,id,before.version())!=1)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_CHANGED","经历版本已变化，请重新读取后核对");
        versions.saveRevisionReceipt(id,key,hash,next);
        return new View(id,next,awards.read(id,next));
    }
    public static Add normalize(Add input,String key){
        if(input==null||input.expectedVersion()==null||input.expectedVersion()<1||input.expectedVersion()>9007199254740991L||key==null||!key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
        String name=text(input.name(),true),level=text(input.levelText(),false);
        if(input.awardedOn()!=null&&(input.awardedOn().getYear()<1000||input.awardedOn().getYear()>9999))throw invalid();
        return new Add(input.expectedVersion(),name,level,input.awardedOn());
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public View update(long actor,String id,String awardId,String key,Update input){
        experiences.read(actor,id);
        validateAwardId(awardId);
        if(input==null)throw invalid();
        var content=normalize(new Add(input.expectedVersion(),input.name(),input.levelText(),input.awardedOn()),key);
        var user=users.lockUser(actor);
        accounts.me(actor);
        if(user==null||!"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        var before=experiences.read(actor,id);
        String requestHash=digest("AWARD_EDIT:"+awardId+":"+hash(content));
        var receipt=versions.revisionReceipt(id,key);
        if(receipt!=null){
            if(!receipt.requestHash().equals(requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同请求");
            return new View(id,receipt.revisionNo(),awards.read(id,receipt.revisionNo()));
        }
        if(before.version()!=content.expectedVersion()||before.version()>=9007199254740991L)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_CHANGED","经历版本已变化，请重新读取后核对");
        var selected=awards.read(id,before.version()).stream().filter(a->a.awardId().equals(awardId)).findFirst()
            .orElseThrow(()->new ApiException(HttpStatus.NOT_FOUND,"EXPERIENCE_AWARD_NOT_FOUND","未找到本条经历的奖项"));
        if(selected.name().equals(content.name())&&selected.levelText().equals(content.levelText())&&Objects.equals(selected.awardedOn(),content.awardedOn()))
            throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_AWARD_UNCHANGED","奖项内容未变化，无需生成新版本");
        if(teams.read(id,before.version())!=null&&events.read(id,before.version())!=null)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_ASSOCIATION_CONFLICT","关联状态不一致，请先核对");
        long next=before.version()+1;
        versions.append(id,next,new Create(before.title(),before.categoryCode(),before.roleText(),before.resultText(),before.startDate(),before.endDate()),clock.instant().truncatedTo(ChronoUnit.MICROS));
        teams.copy(id,before.version(),next);
        events.copy(id,before.version(),next);
        awards.copyExcept(id,before.version(),next,awardId);
        // Insert only into the newly appended revision; historical rows are never updated.
        awards.insert(actor,id,next,awardId,content,selected.createdAt());
        if(versions.advance(actor,id,before.version())!=1)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_CHANGED","经历版本已变化，请重新读取后核对");
        versions.saveRevisionReceipt(id,key,requestHash,next);
        return new View(id,next,awards.read(id,next));
    }
    public static void validateAwardId(String id){
        if(id==null||!id.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"))throw invalid();
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public View remove(long actor,String id,String awardId,String key,Remove input){
        experiences.read(actor,id);
        validateAwardId(awardId);validateRemove(input,key);
        var user=users.lockUser(actor);accounts.me(actor);
        if(user==null||!"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        var before=experiences.read(actor,id);
        String requestHash=digest("AWARD_REMOVE:"+awardId+":"+input.expectedVersion());
        var receipt=versions.revisionReceipt(id,key);
        // Parent ownership and current account status were checked above. Matching the
        // stored command digest binds replay to the originally authorized target.
        if(receipt!=null){
            if(!receipt.requestHash().equals(requestHash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同请求");
            return new View(id,receipt.revisionNo(),awards.read(id,receipt.revisionNo()));
        }
        if(before.version()!=input.expectedVersion()||before.version()>=9007199254740991L)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_CHANGED","经历版本已变化，请重新读取后核对");
        if(awards.read(id,before.version()).stream().noneMatch(a->a.awardId().equals(awardId)))throw new ApiException(HttpStatus.NOT_FOUND,"EXPERIENCE_AWARD_NOT_FOUND","未找到本条经历当前版本的奖项");
        if(teams.read(id,before.version())!=null&&events.read(id,before.version())!=null)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_ASSOCIATION_CONFLICT","关联状态不一致，请先核对");
        long next=before.version()+1;
        versions.append(id,next,new Create(before.title(),before.categoryCode(),before.roleText(),before.resultText(),before.startDate(),before.endDate()),clock.instant().truncatedTo(ChronoUnit.MICROS));
        teams.copy(id,before.version(),next);events.copy(id,before.version(),next);
        awards.copyExcept(id,before.version(),next,awardId);
        if(versions.advance(actor,id,before.version())!=1)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_CHANGED","经历版本已变化，请重新读取后核对");
        versions.saveRevisionReceipt(id,key,requestHash,next);
        return new View(id,next,awards.read(id,next));
    }
    public static void validateRemove(Remove input,String key){
        if(input==null||input.expectedVersion()==null||input.expectedVersion()<1||input.expectedVersion()>9007199254740991L||key==null||!key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
    }
    private static String text(String raw,boolean required){
        if(raw==null||raw.codePoints().anyMatch(Character::isISOControl))throw invalid();String s=raw.strip();
        if(s.codePointCount(0,s.length())>100||(required&&s.isBlank())||s.codePoints().anyMatch(Character::isISOControl))throw invalid();return s;
    }
    private static String hash(Add c){
        var framed=new StringBuilder("AWARD_ADD:");
        for(Object field:new Object[]{c.expectedVersion(),c.name(),c.levelText(),c.awardedOn()}){String s=field==null?"":field.toString();framed.append(s.length()).append(':').append(s);}
        return digest(framed.toString());
    }
    private static String digest(String value){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"EXPERIENCE_AWARD_INVALID","请核对版本、奖项名称、等级说明、日期和操作键");}
}
