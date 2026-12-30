package com.competitionpartner.modules.resume.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.AwardVerificationDtos.*;
import com.competitionpartner.modules.resume.mapper.AwardVerificationMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class AwardVerificationService {
    private final ExperienceService experiences;
    private final UserBlockMapper users;
    private final AwardVerificationMapper settings;
    private final Clock clock;
    public AwardVerificationService(ExperienceService experiences,UserBlockMapper users,AwardVerificationMapper settings,Clock clock){this.experiences=experiences;this.users=users;this.settings=settings;this.clock=clock;}
    public static List<String> validate(Save input,String key){
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<0 || input.expectedVersion()>=9007199254740991L
            || input.expectedContentVersion()==null || input.expectedContentVersion()<1 || input.expectedContentVersion()>9007199254740991L
            || input.awardIds()==null || input.awardIds().size()>20 || !"AWARD_VERIFICATION_V1".equals(input.policyVersion()) || input.consentAccepted()==null
            || (!input.awardIds().isEmpty() && !input.consentAccepted()) || key==null || !key.matches("[A-Za-z0-9_-]{16,100}")) throw invalid();
        var ids=input.awardIds();
        if(ids.stream().anyMatch(v->v==null || !v.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) || new HashSet<>(ids).size()!=ids.size()) throw invalid();
        return ids.stream().sorted().toList();
    }
    public View read(long actor,String id){
        var user=active(actor);var current=experiences.read(actor,id);var s=settings.read(id);
        if(s==null)return new View(0,null,"DISABLED",List.of());
        boolean currentVersion=current.version()==s.contentVersion();
        var items=settings.items(id).stream().map(i->new Selection(i.awardId(),currentVersion && "ADULT".equals(user.ageBand()) && settings.eligible(actor,id,current.version(),i.awardId(),i.requestId())!=null)).toList();
        String state=s.selectedCount()==0?"DISABLED":!currentVersion?"STALE":!"ADULT".equals(user.ageBand())?"AGE_RESTRICTED":items.size()==s.selectedCount() && items.stream().allMatch(Selection::available)?"READY":"REVIEW_UNAVAILABLE";
        return new View(s.version(),s.contentVersion(),state,items);
    }
    public Receipt save(long actor,String id,String key,Save input){
        experiences.read(actor,id);var ids=validate(input,key);var user=active(actor);
        String hash=PrivateEvidenceStore.digest((input.expectedVersion()+":"+input.expectedContentVersion()+":"+String.join(",",ids)+":"+input.policyVersion()+":"+input.consentAccepted()).getBytes(StandardCharsets.UTF_8));
        var old=settings.command(id,key);
        if(old!=null){if(!hash.equals(old.requestHash()))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于其他奖项核验选择");return new Receipt(old.version(),old.contentVersion(),old.selectedCount(),old.recordedAt());}
        if(!ids.isEmpty() && !"ADULT".equals(user.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","仅有效成年账号可开启奖项核验摘要，仍可清空选择");
        var current=experiences.read(actor,id);var before=settings.read(id);
        if(current.version()!=input.expectedContentVersion() || (before==null?0:before.version())!=input.expectedVersion())throw changed();
        var items=new ArrayList<AwardVerificationMapper.Item>();
        for(String award:ids){String request=settings.approved(actor,id,current.version(),award);if(request==null)throw new ApiException(HttpStatus.CONFLICT,"AWARD_VERIFICATION_UNAVAILABLE","所选奖项没有当前版本的有效奖项通过结论");items.add(new AwardVerificationMapper.Item(award,request));}
        var after=new AwardVerificationMapper.Settings(input.expectedVersion()+1,current.version(),ids.size(),clock.instant().truncatedTo(ChronoUnit.MICROS));
        settings.clear(id);settings.save(actor,id,after);for(var item:items)settings.item(id,current.version(),item);
        settings.remember(id,key,hash,after,input.consentAccepted());for(var item:items)settings.rememberItem(id,key,current.version(),item);
        return new Receipt(after.version(),after.contentVersion(),after.selectedCount(),after.recordedAt());
    }
    private UserBlockMapper.LockedUser active(long actor){var u=users.lockUser(actor);if(u==null || !"ACTIVE".equals(u.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");return u;}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"AWARD_VERIFICATION_INVALID","请核对版本、逐项选择、策略和明确确认");}
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"AWARD_VERIFICATION_CHANGED","经历或奖项核验设置已变化，请重新读取");}
}
