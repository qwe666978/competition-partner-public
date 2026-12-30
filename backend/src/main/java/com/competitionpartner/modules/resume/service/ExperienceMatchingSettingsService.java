package com.competitionpartner.modules.resume.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.ExperienceMatchingSettingsDtos;
import com.competitionpartner.modules.resume.dto.ExperienceMatchingSettingsDtos.*;
import com.competitionpartner.modules.resume.mapper.ExperienceMatchingSettingsMapper;
import com.competitionpartner.modules.resume.mapper.ExperienceMatchingSettingsMapper.Stored;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class ExperienceMatchingSettingsService {
    private final ExperienceMatchingSettingsMapper settings;
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final Clock clock;
    private final ObjectMapper json = new ObjectMapper();
    public ExperienceMatchingSettingsService(ExperienceMatchingSettingsMapper settings,
            AccountService accounts,UserBlockMapper users,Clock clock) {
        this.settings=settings;this.accounts=accounts;this.users=users;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public View read(long actor) {
        accounts.me(actor);
        var stored=settings.read(actor);
        var zero=new HashSet<>(settings.zeros(actor));
        var counts=new EnumMap<Category,Long>(Category.class);
        settings.counts(actor).forEach(c -> counts.put(c.categoryCode(),c.count()));
        var domains=Arrays.stream(Category.values()).map(category -> {
            long count=counts.getOrDefault(category,0L);
            if(count>0)return new DomainState(category,State.SELF_REPORTED,count);
            return zero.contains(category)?new DomainState(category,State.DECLARED_ZERO,0L):new DomainState(category,State.UNDECLARED,null);
        }).toList();
        return new View(ExperienceMatchingSettingsDtos.POLICY,stored==null?0:stored.version(),
            stored!=null && stored.useForMatching(),stored!=null && stored.displaySummary(),domains);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt save(long actor,String key,Update input) {
        accounts.me(actor);
        var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        validate(input,key);
        var zeros=input.zeroExperienceDomains().stream().sorted().toList();
        String hash=digest(input.expectedVersion()+":"+input.useForMatching()+":"+input.displaySummary()+":"+json.writeValueAsString(zeros));
        var replay=settings.request(actor,key);
        if(replay!=null) {
            if(!hash.equals(replay.requestHash()))throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","操作键已用于不同内容，请核对原请求");
            // This is a historical receipt, never a new grant or a live count.
            return json.readValue(replay.responseJson(),Receipt.class);
        }
        if(input.useForMatching() && !"ADULT".equals(user.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前仅有效成年账号可开启经验授权，其他年龄仍可关闭");
        var before=settings.read(actor);
        long version=before==null?0:before.version();
        if(version!=input.expectedVersion() || version>=ExperienceMatchingSettingsDtos.MAX_VERSION)throw changed();
        if(settings.counts(actor).stream().anyMatch(c -> c.count()>0 && zeros.contains(c.categoryCode())))
            throw new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_ZERO_CONFLICT","所选领域已有当前自填经历，不能声明为零次");
        var next=new Stored(version+1,input.useForMatching(),input.displaySummary());
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(before==null)settings.insert(actor,next,now);
        else if(settings.update(actor,version,next,now)!=1)throw changed();
        settings.clearZeros(actor);
        zeros.forEach(category -> settings.addZero(actor,category));
        settings.event(actor,next,"SETTINGS_SAVED",null,json.writeValueAsString(zeros),now);
        var receipt=new Receipt(ExperienceMatchingSettingsDtos.POLICY,next.version(),next.useForMatching(),next.displaySummary(),zeros);
        settings.remember(actor,key,hash,json.writeValueAsString(receipt),now);
        return receipt;
    }
    /** Called only inside an experience write after acquiring the same user lock. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void invalidateZero(long actor,String categoryCode) {
        var category=Category.valueOf(categoryCode);
        if(settings.removeZero(actor,category)==0)return;
        var before=settings.read(actor);
        if(before==null || before.version()>=ExperienceMatchingSettingsDtos.MAX_VERSION)throw changed();
        var next=new Stored(before.version()+1,before.useForMatching(),before.displaySummary());
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(settings.update(actor,before.version(),next,now)!=1)throw changed();
        settings.event(actor,next,"ZERO_INVALIDATED",category,json.writeValueAsString(settings.zeros(actor).stream().sorted().toList()),now);
    }
    public static void validate(Update input,String key) {
        if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}") || input==null || !ExperienceMatchingSettingsDtos.POLICY.equals(input.policyVersion()) ||
            input.expectedVersion()==null || input.expectedVersion()<0 || input.expectedVersion()>ExperienceMatchingSettingsDtos.MAX_VERSION ||
            input.useForMatching()==null || input.displaySummary()==null || !Boolean.TRUE.equals(input.confirmed()) ||
            input.zeroExperienceDomains()==null || input.zeroExperienceDomains().size()>Category.values().length ||
            input.zeroExperienceDomains().stream().anyMatch(Objects::isNull) || new HashSet<>(input.zeroExperienceDomains()).size()!=input.zeroExperienceDomains().size())
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请完整确认版本、两个经验授权和不重复的零经验领域");
        if(input.displaySummary() && !input.useForMatching())throw new ApiException(HttpStatus.BAD_REQUEST,"EXPERIENCE_DISPLAY_REQUIRES_USE","展示经验摘要必须同时允许匹配使用，撤销使用时请同时撤销展示");
    }
    private static ApiException changed(){return new ApiException(HttpStatus.CONFLICT,"EXPERIENCE_MATCHING_CHANGED","经验设置已变化，请重新读取后核对");}
    private static String digest(String value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 unavailable",e);}
    }
}
