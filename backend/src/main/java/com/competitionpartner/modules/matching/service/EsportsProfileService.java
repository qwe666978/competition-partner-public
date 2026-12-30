package com.competitionpartner.modules.matching.service;

import static com.competitionpartner.modules.matching.dto.EsportsDtos.*;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.user.service.AccountService;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.util.*;

@Service
public class EsportsProfileService {
    private final EsportsProfileMapper profiles;
    private final EsportsCatalogMapper catalog;
    private final GameCatalogMapper games;
    private final GamePlatformMapper platforms;
    private final GameRegionMapper regions;
    private final AccountService accounts;
    private final UserBlockMapper users;
    public EsportsProfileService(EsportsProfileMapper profiles,EsportsCatalogMapper catalog,GameCatalogMapper games,
            GamePlatformMapper platforms,GameRegionMapper regions,AccountService accounts,UserBlockMapper users) {
        this.profiles=profiles;this.catalog=catalog;this.games=games;this.platforms=platforms;
        this.regions=regions;this.accounts=accounts;this.users=users;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<Profile> list(long actor) {
        accounts.me(actor);
        return profiles.contexts(actor).stream().map(c->view(actor,c)).toList();
    }
    private Profile view(long actor,Context c) {
        long region=id(c.regionId());
        var saved=profiles.own(actor,region);
        if(saved==null) return new Profile(c,0,Mode.UNKNOWN,List.of(),null,null,null,null,c.selectable());
        var roles=profiles.roles(actor,region);
        var season=saved.seasonId()==null?null:catalog.season(id(c.gameId()),saved.seasonId());
        String tierName=season==null?null:catalog.tiers(season.id()).get(saved.tier().intValue()-1);
        return new Profile(c,saved.version(),saved.roleMode(),roles,season==null?null:Long.toString(season.id()),
            season==null?null:season.name(),saved.tier(),tierName,c.selectable() && (season==null || season.enabled())
            && roles.stream().allMatch(NamedRole::enabled));
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Profile save(long actor,long region,ProfileInput input) {
        // 与父意愿保存共用同一账号锁，先检查当前选择，再按游戏、平台、区服顺序锁定词典。
        users.lockUser(actor);
        accounts.me(actor);
        var c=profiles.contexts(actor).stream().filter(v->id(v.regionId())==region).findFirst().orElseThrow(
            com.competitionpartner.modules.matching.dto.EsportsDtos::unavailable);
        var old=profiles.own(actor,region);
        if((old==null?0:old.version())!=input.expectedVersion()) throw stale();
        var parent=profiles.parent(region);
        var roles=new TreeSet<Long>();
        for(String value:input.roleIds()) if(!roles.add(id(value))) throw invalid();
        if((input.roleMode()==Mode.SELECTED)!=!roles.isEmpty() || (input.tier()==null)!=(input.seasonId()==null)) throw invalid();
        if(input.roleMode()!=Mode.UNKNOWN || input.seasonId()!=null) {
            if(!c.selectable() || !games.selectionLock(parent.gameId()).enabled
                || !platforms.selectionLock(parent.gameId(),parent.platformId()).enabled
                || !regions.selectionLock(parent.platformId(),region).enabled) throw stale();
            for(long role:roles) {
                var option=catalog.role(parent.gameId(),role);
                if(option==null || !option.enabled()) throw stale();
            }
            if(input.seasonId()!=null) {
                var season=catalog.season(parent.gameId(),id(input.seasonId()));
                if(season==null || !season.enabled() || input.tier()>catalog.tiers(season.id()).size()) throw stale();
            }
        }
        profiles.put(actor,region,parent,input);
        profiles.clear(actor,region);
        for(long role:roles) profiles.add(actor,region,parent.gameId(),role);
        return view(actor,c);
    }
}
