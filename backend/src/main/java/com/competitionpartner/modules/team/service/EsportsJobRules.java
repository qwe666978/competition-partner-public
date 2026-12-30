package com.competitionpartner.modules.team.service;

import static com.competitionpartner.modules.matching.dto.EsportsDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.team.mapper.EsportsJobMapper.Rule;
import com.competitionpartner.modules.matching.mapper.EsportsCatalogMapper;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class EsportsJobRules {
    private final EsportsCatalogMapper catalog;
    private final EsportsJobMapper jobs;
    private final TeamGameMapper games;
    private final TeamGameRegionMapper regions;
    public EsportsJobRules(EsportsCatalogMapper catalog,EsportsJobMapper jobs,TeamGameMapper games,TeamGameRegionMapper regions) {
        this.catalog=catalog;this.jobs=jobs;this.games=games;this.regions=regions;
    }

    public static Rule normalize(long game,long region,RequirementInput input) {
        boolean specific=input.roleMode()==Mode.SELECTED;
        if(specific!=(input.roleId()!=null) || !specific && input.requiredRole()) throw invalid();
        if(input.seasonId()==null) {
            if(input.minTier()!=null || input.maxTier()!=null || input.targetTier()!=null) throw invalid();
        } else if(input.minTier()==null || input.maxTier()==null || input.minTier()>input.maxTier()
                || input.targetTier()!=null && (input.targetTier()<input.minTier() || input.targetTier()>input.maxTier())) throw invalid();
        return new Rule(game,region,input.roleMode(),specific?id(input.roleId()):null,input.requiredRole(),
            input.seasonId()==null?null:id(input.seasonId()),input.minTier(),input.maxTier(),input.targetTier());
    }

    /** 上层已按顺序锁定团队和游戏，避免停用与送审、批准交错。 */
    public boolean valid(Rule rule,long game,long region) {
        if(rule.gameId()!=game || rule.regionId()!=region) return false;
        if(rule.playRoleId()!=null) {
            var role=catalog.role(game,rule.playRoleId());
            if(role==null || !role.enabled()) return false;
        }
        if(rule.seasonId()!=null) {
            var season=catalog.season(game,rule.seasonId());
            if(season==null || !season.enabled() || rule.maxTier()>catalog.tiers(rule.seasonId()).size()) return false;
        }
        return true;
    }
    public void freeze(long team,long submission) {
        var configured=jobs.configured(team,false);
        if(configured.isEmpty()) return;
        var game=games.selected(team);
        var region=regions.selected(team);
        if(game==null || region==null) throw stale();
        for(long id:configured) if(!valid(jobs.draft(id),game,region)) throw stale();
        if(jobs.copy(submission,team)!=configured.size()) throw stale();
    }
    public boolean available(long submission) {
        var list=jobs.snapshots(submission);
        if(list.isEmpty()) return true;
        var game=games.submitted(submission);
        var region=regions.submitted(submission);
        return game!=null && region!=null && list.stream().allMatch(r->valid(r,id(game.id()),id(region.id())));
    }
    public com.competitionpartner.modules.team.dto.PublicRecruitmentDtos.GameContext context(long submission){
        return jobs.publicContext(submission);
    }
    public Requirement submitted(long submission,long position){return describe(jobs.submitted(submission,position));}
    public Requirement draft(long position){return describe(jobs.draft(position));}
    public Requirement describe(Rule rule) {
        if(rule==null) return null;
        // 名称、等级和位置编码创建后不可修改，读历史时不替换成当前赛季。
        var role=rule.playRoleId()==null?null:catalog.role(rule.gameId(),rule.playRoleId());
        var season=rule.seasonId()==null?null:catalog.season(rule.gameId(),rule.seasonId());
        return new Requirement(rule.roleMode(),role==null?null:Long.toString(role.id()),role==null?null:role.name(),
            rule.requiredRole(),season==null?null:Long.toString(season.id()),season==null?null:season.name(),
            rule.minTier(),rule.maxTier(),rule.targetTier(),season==null?List.of():catalog.tiers(season.id()));
    }
}
