package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import static com.competitionpartner.modules.matching.dto.EsportsDtos.*;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.matching.mapper.EsportsCatalogMapper.Entry;
import com.competitionpartner.modules.user.service.AccountService;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class EsportsCatalogService {
    private final GameCatalogMapper games;
    private final EsportsCatalogMapper catalog;
    private final AccountService accounts;
    public EsportsCatalogService(GameCatalogMapper games,EsportsCatalogMapper catalog,AccountService accounts) {
        this.games=games;this.catalog=catalog;this.accounts=accounts;
    }
    private void check(long actor,boolean all) {
        var me=accounts.me(actor);
        if(all && !me.roles().contains("ADMIN")) throw new ApiException(HttpStatus.FORBIDDEN,"ACCESS_DENIED","仅管理员可维护位置和赛季");
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Catalog read(long actor,long game,boolean all) {
        check(actor,all);
        var g=games.find(game);
        if(g==null || !all && !g.enabled) throw unavailable();
        return new Catalog(Long.toString(game),g.name,g.enabled,
            catalog.roles(game,all).stream().map(e->option(e,List.of())).toList(),
            catalog.seasons(game,all).stream().map(e->option(e,catalog.tiers(e.id()))).toList());
    }
    private static Option option(Entry e,List<String> tiers) {
        return new Option(Long.toString(e.id()),e.code(),e.name(),e.enabled(),e.version(),tiers);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Option create(long actor,long game,CatalogInput input) {
        check(actor,true);
        if(games.lock(game)==null) throw unavailable();
        String code=GameRegionService.code(input.code()), name=GameRegionService.name(input.name());
        var tiers=input.tiers().stream().map(GameRegionService::name).toList();
        if((input.kind()==Kind.ROLE && !tiers.isEmpty()) || (input.kind()==Kind.SEASON && tiers.size()<2)
            || new HashSet<>(tiers).size()!=tiers.size()) throw invalid();
        try {
            if(input.kind()==Kind.ROLE) catalog.insertRole(game,code,name);
            else catalog.insertSeason(game,code,name);
            long id=catalog.inserted();
            for(int i=0;i<tiers.size();i++) catalog.addTier(id,i+1,tiers.get(i));
            catalog.audit(game,actor,input.kind().name(),id,1,false,input.reason().strip());
            return new Option(Long.toString(id),code,name,false,1,tiers);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT,"ESPORTS_DUPLICATE","该游戏的编码或等级名称重复");
        }
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Option change(long actor,long game,Kind kind,long item,Change change) {
        check(actor,true);
        // 同游戏所有目录变更先锁游戏行。换季必须先明确停用旧赛季，数据库还保留唯一约束。
        if(games.lock(game)==null) throw unavailable();
        var before=kind==Kind.ROLE?catalog.role(game,item):catalog.season(game,item);
        if(before==null) throw unavailable();
        if(before.version()!=change.expectedVersion() || before.enabled()==change.enabled()) throw stale();
        if(kind==Kind.SEASON && change.enabled() && !catalog.seasons(game,false).isEmpty())
            throw new ApiException(HttpStatus.CONFLICT,"ESPORTS_ACTIVE_SEASON","请先停用该游戏原有的启用赛季，旧资料不会自动换算");
        int updated=kind==Kind.ROLE?catalog.toggleRole(item,before.version(),change.enabled()):
            catalog.toggleSeason(item,before.version(),change.enabled());
        if(updated!=1) throw stale();
        catalog.audit(game,actor,kind.name(),item,before.version()+1,change.enabled(),change.reason().strip());
        return new Option(Long.toString(item),before.code(),before.name(),change.enabled(),before.version()+1,
            kind==Kind.SEASON?catalog.tiers(item):List.of());
    }
}
