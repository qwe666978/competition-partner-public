package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.mapper.RecommendationPrivacyMapper;
import com.competitionpartner.modules.matching.mapper.RecommendationPrivacyMapper.*;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.dto.PersonalLocationDtos;
import java.time.Clock;
import java.util.*;
import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class RecommendationSharingService {
    public static final List<String> FIELDS=List.of("PROJECT","POSITION","LEVEL","TIME","VENUE");
    private final RecommendationPrivacyMapper mapper;private final UserBlockMapper accounts;private final Clock clock;
    public RecommendationSharingService(RecommendationPrivacyMapper mapper,UserBlockMapper accounts,Clock clock){this.mapper=mapper;this.accounts=accounts;this.clock=clock;}
    public record Field(boolean selected,boolean effective,boolean useEnabled) {}
    public record Settings(long version,Map<String,Field> fields) {public Settings{fields=Map.copyOf(fields);}}
    public record Update(@NotNull @PositiveOrZero @JsonDeserialize(using=PersonalLocationDtos.VersionValue.class) Long expectedVersion,
                         @NotNull @JsonDeserialize(using=PersonalLocationDtos.BooleanValue.class) Boolean confirmed,
                         @NotNull @JsonDeserialize(contentUsing=PersonalLocationDtos.BooleanValue.class) Map<String,Boolean> fields) {}
    @Transactional(readOnly=true)
    public Settings read(long actor){return settings(mapper.read(actor),uses(actor));}
    @Transactional
    public Settings save(long actor,Update request) {
        if(request==null || !Boolean.TRUE.equals(request.confirmed()) || request.fields()==null || !request.fields().keySet().equals(Set.copyOf(FIELDS)) || request.fields().values().stream().anyMatch(Objects::isNull))throw invalid();
        var account=accounts.lockUser(actor);if(account==null || !"ACTIVE".equals(account.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(!"ADULT".equals(account.ageBand()) && request.fields().containsValue(true))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","仅有效成年账号可开启展示授权");
        var old=mapper.read(actor);long version=old==null?0:old.version();
        if(request.expectedVersion()==null || request.expectedVersion()!=version)throw new ApiException(HttpStatus.CONFLICT,"SHARING_VERSION_CONFLICT","设置已更新，请重新读取并确认");
        var uses=uses(actor);var bindings=new HashMap<String,Long>();
        for(String key:FIELDS){boolean selected=request.fields().get(key);var use=uses.get(key);
            if(selected && (use==null || !use.enabled()))throw new ApiException(HttpStatus.BAD_REQUEST,"MATCHING_USE_REQUIRED","请先开启对应体育字段的匹配使用授权，再确认展示");
            bindings.put(key,selected?use.version():0L);
        }
        var f=request.fields();var stored=new Stored(version+1,f.get("PROJECT"),f.get("POSITION"),f.get("LEVEL"),f.get("TIME"),f.get("VENUE"),bindings.get("PROJECT"),bindings.get("POSITION"),bindings.get("LEVEL"),bindings.get("TIME"),bindings.get("VENUE"));
        if(old==null)mapper.insert(actor,stored,clock.instant());else if(mapper.update(actor,version,stored,clock.instant())!=1)throw new ApiException(HttpStatus.CONFLICT,"SHARING_VERSION_CONFLICT","设置已更新，请重新读取");
        return settings(stored,uses);
    }
    public Set<String> effective(long actor){var view=settings(mapper.read(actor),uses(actor));var fields=new HashSet<String>();view.fields().forEach((key,value)->{if(value.effective())fields.add(key);});return Set.copyOf(fields);}
    private Map<String,Use> uses(long actor){var uses=new HashMap<String,Use>();for(var use:mapper.uses(actor))uses.put(use.field(),use);return uses;}
    private static Settings settings(Stored s,Map<String,Use> uses) {
        boolean[] selected=s==null?new boolean[5]:new boolean[]{s.shareProject(),s.sharePosition(),s.shareLevel(),s.shareTime(),s.shareVenue()};
        long[] bound=s==null?new long[5]:new long[]{s.projectUseVersion(),s.positionUseVersion(),s.levelUseVersion(),s.timeUseVersion(),s.venueUseVersion()};
        var fields=new LinkedHashMap<String,Field>();for(int i=0;i<FIELDS.size();i++){String key=FIELDS.get(i);var use=uses.get(key);boolean enabled=use!=null && use.enabled();fields.put(key,new Field(selected[i],selected[i] && enabled && use.version()==bound[i],enabled));}
        return new Settings(s==null?0:s.version(),fields);
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请明确确认五项体育摘要授权，不接受缺项或额外字段");}
}
