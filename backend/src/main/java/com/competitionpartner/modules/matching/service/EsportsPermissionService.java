package com.competitionpartner.modules.matching.service;

import static com.competitionpartner.modules.matching.dto.EsportsDtos.*;
import com.competitionpartner.modules.matching.mapper.EsportsPermissionMapper;
import com.competitionpartner.modules.matching.mapper.EsportsPermissionMapper.Source;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class EsportsPermissionService {
    private final EsportsPermissionMapper grants;
    private final AccountService accounts;
    private final UserBlockMapper users;
    public EsportsPermissionService(EsportsPermissionMapper grants,AccountService accounts,UserBlockMapper users) {
        this.grants=grants;this.accounts=accounts;this.users=users;
    }
    private Map<Field,Source> sources(long actor) {
        var sources=new EnumMap<Field,Source>(Field.class);
        for(var field:Field.values()) {
            boolean independent=field==Field.ROLE || field==Field.RANK;
            sources.put(field,new Source(field,0,independent,independent));
        }
        for(var s:grants.sources(actor)) sources.put(s.feature(),s);
        return sources;
    }
    private Map<Field,Grant> effective(long actor) {
        var fields=new EnumMap<Field,Grant>(Field.class);
        var sources=sources(actor);
        for(var s:sources.values()) fields.put(s.feature(),new Grant(s.version(),s.allowed(),s.allowed() && s.displayable(),false,false));
        for(var row:grants.grants(actor)) {
            var s=sources.get(row.feature());
            // 旧来源被撤销后再开启，也不会复活旧授权。
            if(s.allowed() && s.version()==row.sourceVersion())
                fields.put(row.feature(),new Grant(s.version(),true,s.displayable(),true,s.displayable() && row.shareSummary()));
        }
        return fields;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Permissions read(long actor) {
        accounts.me(actor);
        return new Permissions(grants.version(actor),effective(actor));
    }
    /** 调用方在同一只读快照内已检查用户有效、成年和当前队长权限。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public Set<Field> allowed(long actor,boolean external) {
        var allowed=EnumSet.noneOf(Field.class);
        effective(actor).forEach((field,grant)->{if(grant.use() && (!external || grant.share()))allowed.add(field);});
        return allowed;
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Permissions save(long actor,GrantInput input) {
        var account=users.lockUser(actor);
        accounts.me(actor);
        if(!input.fields().keySet().equals(EnumSet.allOf(Field.class))) throw invalid();
        if(grants.version(actor)!=input.expectedVersion()) throw stale();
        var sources=sources(actor);
        for(var key:Field.values()) {
            var item=input.fields().get(key);
            var src=sources.get(key);
            // 其他窗口撤回再开启过前置授权时，旧表单不能借一次无关修改重新绑定它。
            // 纯撤权路径不依赖旧的来源版本，随时允许关闭。
            if(item!=null && item.use() && item.expectedSourceVersion()!=src.version()) throw stale();
            if(item==null || item.share() && (!item.use() || !src.displayable())
                || item.use() && (!src.allowed() || !"ADULT".equals(account.ageBand()))) throw invalid();
        }
        grants.bump(actor);
        grants.clear(actor);
        input.fields().forEach((key,item)->{
            if(item.use()) grants.grant(actor,key,sources.get(key).version(),item.share());
        });
        return read(actor);
    }
}
