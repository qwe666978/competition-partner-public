package com.competitionpartner.modules.resume.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.ExperienceDtos.Create;
import com.competitionpartner.modules.resume.dto.ExperienceEventDtos.*;
import com.competitionpartner.modules.resume.mapper.*;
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
public class ExperienceEventService {
    private final ExperienceService experiences;
    private final ExperienceMapper versions;
    private final ExperienceEventMapper events;
    private final ExperienceLinkMapper teams;
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final Clock clock;
    private final ExperienceAwardMapper awards;
    public ExperienceEventService(ExperienceService experiences,ExperienceMapper versions,ExperienceEventMapper events,ExperienceLinkMapper teams,AccountService accounts,UserBlockMapper users,Clock clock,ExperienceAwardMapper awards){this.awards=awards;this.experiences=experiences;this.versions=versions;this.events=events;this.teams=teams;this.accounts=accounts;this.users=users;this.clock=clock;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Candidates candidates(long actor,String id,String q,int page,int size){var own=experiences.read(actor,id);if(page<1||page>1000000||size<1||size>50)throw invalid();var pattern=pattern(q);return new Candidates(events.candidates(own.categoryCode(),pattern,size,(long)(page-1)*size),events.count(own.categoryCode(),pattern),page,size);}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public View read(long actor,String id,Long version){var own=experiences.read(actor,id);long selected=version==null?own.version():version;if(selected<1||selected>9007199254740991L)throw invalid();if(versions.readVersion(actor,id,selected)==null)throw missing();return new View(id,selected,events.read(id,selected));}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public View change(long actor,String id,String key,Change input){
        experiences.read(actor,id);validate(input,key);
        // Source -> user lock order agrees with competition/team operations. Lock even a hidden
        // source without projecting it; exact old-key replay is authorized before visibility checks.
        if("LINK".equals(input.action()))events.lockScope(Long.parseLong(input.scopeId()));
        var user=users.lockUser(actor);accounts.me(actor);
        if(user==null||!"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        var before=experiences.read(actor,id);String hash=digest("EVENT_LINK:"+input.expectedVersion()+":"+input.action()+":"+input.scopeId()+":"+input.expectedCompetitionRevisionId());var receipt=versions.revisionReceipt(id,key);
        if(receipt!=null){if(!receipt.requestHash().equals(hash))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同请求");return new View(id,receipt.revisionNo(),events.read(id,receipt.revisionNo()));}
        if(before.version()!=input.expectedVersion()||before.version()>=9007199254740991L)throw changed();
        var old=events.read(id,before.version());Candidate selected=null;
        if("LINK".equals(input.action())){
            if(teams.read(id,before.version())!=null)throw conflict();
            selected=events.source(Long.parseLong(input.scopeId()));if(selected==null)throw missing();
            if(!selected.competitionRevisionId().equals(input.expectedCompetitionRevisionId()))throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_EVENT_SOURCE_CHANGED","公开赛事来源已变化，请重新选择");
            if(!selected.categoryCode().equals(before.categoryCode()))throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_LINK_DOMAIN_MISMATCH","经历领域与赛事来源不一致");
            if(old!=null&&old.scopeId().equals(selected.scopeId())&&old.competitionRevisionId().equals(selected.competitionRevisionId()))throw unchanged();
        }else if(old==null)throw unchanged();
        long next=before.version()+1;var now=clock.instant().truncatedTo(ChronoUnit.MICROS);versions.append(id,next,new Create(before.title(),before.categoryCode(),before.roleText(),before.resultText(),before.startDate(),before.endDate()),now);
        awards.copy(id,before.version(),next);
        if(selected!=null)events.insert(actor,id,next,selected,now);
        if(versions.advance(actor,id,before.version())!=1)throw changed();versions.saveRevisionReceipt(id,key,hash,next);return new View(id,next,events.read(id,next));
    }
    public static void validate(Change input,String key){if(key==null||!key.matches("[A-Za-z0-9_-]{16,100}")||input==null||input.expectedVersion()==null||input.expectedVersion()<1||input.expectedVersion()>9007199254740991L)throw invalid();if("UNLINK".equals(input.action())){if(input.scopeId()!=null||input.expectedCompetitionRevisionId()!=null)throw invalid();return;}if(!"LINK".equals(input.action())||!positive(input.scopeId())||!positive(input.expectedCompetitionRevisionId()))throw invalid();}
    private static boolean positive(String v){if(v==null||!v.matches("[1-9][0-9]{0,18}"))return false;try{Long.parseLong(v);return true;}catch(NumberFormatException e){return false;}}
    public static String pattern(String q){if(q==null)return null;if(q.codePoints().anyMatch(Character::isISOControl))throw invalid();if(q.isBlank())return null;String value=q.strip();if(value.codePointCount(0,value.length())>100)throw invalid();return "%"+value.replace("!","!!").replace("%","!%").replace("_","!_")+"%";}
    private static String digest(String v){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(v.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"EXPERIENCE_EVENT_INVALID","请核对版本、明确操作、赛事范围/来源版本及查询");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"EXPERIENCE_EVENT_NOT_FOUND","未找到可关联的公开赛事或本人历史版本");}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_CHANGED","经历版本已变化，请重新读取");}
    private static ApiException conflict(){return new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_ASSOCIATION_CONFLICT","请先明确解除团队关联，再切换为独立赛事关联");}
    private static ApiException unchanged(){return new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_LINK_UNCHANGED","当前赛事关联未变化");}
}
