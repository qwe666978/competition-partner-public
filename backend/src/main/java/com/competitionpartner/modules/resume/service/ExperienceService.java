package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.*;
import com.competitionpartner.modules.resume.mapper.ExperienceMapper;
import com.competitionpartner.modules.resume.mapper.ExperienceAwardMapper;
import com.competitionpartner.modules.resume.mapper.ExperienceLinkMapper;
import com.competitionpartner.modules.resume.mapper.ExperienceEventMapper;
import com.competitionpartner.modules.user.service.AccountService;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ExperienceService {
    private final ExperienceMapper mapper;
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final Clock clock;
    private final ExperienceAwardMapper awards;
    private final ExperienceLinkMapper links;
    private final ExperienceEventMapper events;
    private final ExperienceMatchingSettingsService matchingSettings;
    public ExperienceService(ExperienceMapper mapper,AccountService accounts,UserBlockMapper users,Clock clock,ExperienceLinkMapper links,ExperienceEventMapper events,ExperienceAwardMapper awards,ExperienceMatchingSettingsService matchingSettings){this.matchingSettings=matchingSettings;this.awards=awards;this.mapper=mapper;this.accounts=accounts;this.users=users;this.clock=clock;this.links=links;this.events=events;}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Item create(long actor,String key,Create input){
        accounts.me(actor);
        var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
        var content=normalize(input);
        String hash=hash(content);
        var receipt=mapper.receipt(actor,key);
        if(receipt!=null){
            if(!receipt.requestHash().equals(hash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同内容，请核对原请求");
            return mapper.readVersion(actor,receipt.id(),1);
        }
        String id=UUID.randomUUID().toString();
        mapper.insert(id,actor,key,hash,clock.instant().truncatedTo(ChronoUnit.MICROS));
        mapper.revision(id,content);
        matchingSettings.invalidateZero(actor,content.categoryCode());
        return mapper.read(actor,id);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor,int page,int size){
        accounts.me(actor);if(page<1 || page>1000000 || size<1 || size>50)throw invalid();
        return new Page(mapper.list(actor,size,(long)(page-1)*size),mapper.count(actor),page,size);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Overview overview(long actor) {
        accounts.me(actor);
        return new Overview(mapper.domains(actor), mapper.currentAwardCount(actor),
                mapper.recentAwards(actor), mapper.publications(actor));
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public java.util.List<OwnerStatus> statuses(long actor,java.util.List<String> ids) {
        accounts.me(actor);
        if (ids == null || ids.isEmpty() || ids.size() > 50 || ids.stream().distinct().count() != ids.size()
            || ids.stream().anyMatch(id -> id == null || !id.matches("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}"))) {
            throw invalid();
        }
        var results = mapper.statuses(actor,ids);
        if (results.size() != ids.size()) {
            throw new ApiException(HttpStatus.NOT_FOUND,"EXPERIENCE_NOT_FOUND","未找到可访问的经历");
        }
        return results;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Item read(long actor,String id){
        accounts.me(actor);var item=mapper.read(actor,id);
        if(item==null)throw new ApiException(HttpStatus.NOT_FOUND,"EXPERIENCE_NOT_FOUND","未找到该经历");return item;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Item update(long actor,String id,String key,Update input){
        accounts.me(actor);var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        var before=read(actor,id); // Object authorization precedes any receipt lookup.
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}") || input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.expectedVersion()>9007199254740991L)throw invalid();
        var content=normalize(input.content());String hash=input.expectedVersion()+":"+hash(content);
        // Persist a fixed-size digest of both expected version and normalized content.
        hash=digest(hash);
        var receipt=mapper.revisionReceipt(id,key);
        if(receipt!=null){if(!receipt.requestHash().equals(hash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同内容，请核对原请求");return mapper.readVersion(actor,id,receipt.revisionNo());}
        if(before.version()!=input.expectedVersion() || before.version()>=9007199254740991L)throw changed();
        var association=links.read(id,before.version());
        var event=events.read(id,before.version());
        if(association!=null&&event!=null)throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_ASSOCIATION_CONFLICT","关联状态不一致，请先核对");
        if(association!=null && !association.categoryCode().equals(content.categoryCode()))throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_LINK_DOMAIN_MISMATCH","修改后的领域与关联来源不一致，请先明确解除关联");
        if(event!=null&&!event.categoryCode().equals(content.categoryCode()))throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_LINK_DOMAIN_MISMATCH","修改后的领域与关联赛事不一致，请先明确解除关联");
        long next=before.version()+1;
        mapper.append(id,next,content,clock.instant().truncatedTo(ChronoUnit.MICROS));
        links.copy(id,before.version(),next);
        events.copy(id,before.version(),next);
        awards.copy(id,before.version(),next);
        if(mapper.advance(actor,id,before.version())!=1)throw changed();
        matchingSettings.invalidateZero(actor,content.categoryCode());
        mapper.saveRevisionReceipt(id,key,hash,next);
        return mapper.readVersion(actor,id,next);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public History history(long actor,String id,int page,int size){
        var current=read(actor,id);if(page<1 || page>1000000 || size<1 || size>50)throw invalid();
        return new History(mapper.history(actor,id,size,(long)(page-1)*size),current.version(),page,size);
    }
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_CHANGED","经历版本已变化，请重新读取后核对");}
    public static Create normalize(Create c){
        if(c==null || c.categoryCode()==null || !Set.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS","SPORTS","ESPORTS","OTHER").contains(c.categoryCode()))throw invalid();
        String title=text(c.title(),100,true),role=text(c.roleText(),200,false),result=text(c.resultText(),2000,false);
        for(LocalDate date:new LocalDate[]{c.startDate(),c.endDate()})if(date!=null && (date.getYear()<1000 || date.getYear()>9999))throw invalid();
        if(c.startDate()!=null && c.endDate()!=null && c.startDate().isAfter(c.endDate()))throw invalid();
        return new Create(title,c.categoryCode(),role,result,c.startDate(),c.endDate());
    }
    private static String text(String value,int max,boolean required){
        if(value==null)throw invalid();String s=value.strip();
        if(s.codePointCount(0,s.length())>max || (required && s.isBlank()) || s.codePoints().anyMatch(x->Character.isISOControl(x) && x!='\n' && x!='\t'))throw invalid();return s;
    }
    private static String hash(Create c){
        // Length framing avoids ambiguous concatenation; dates and text stay out of logs.
        var framed=new StringBuilder();
        for(Object v:new Object[]{c.title(),c.categoryCode(),c.roleText(),c.resultText(),c.startDate(),c.endDate()}){String s=v==null?"":v.toString();framed.append(s.length()).append(':').append(s);}
        return digest(framed.toString());
    }
    private static String digest(String value){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 unavailable",e);}
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"EXPERIENCE_INVALID","请检查标题、领域、角色、成果、日期或操作键");}
}
