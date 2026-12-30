package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.mapper.GameRegionMapper;
import com.competitionpartner.modules.team.dto.TeamGameRegionDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class TeamGameRegionRules {
    private final TeamGameRegionMapper mapper;
    private final TeamGamePlatformMapper platforms;
    private final TeamGamePlatformRules platformRules;
    private final GameRegionMapper regions;
    public TeamGameRegionRules(TeamGameRegionMapper mapper,TeamGamePlatformMapper platforms,TeamGamePlatformRules platformRules,GameRegionMapper regions){this.mapper=mapper;this.platforms=platforms;this.platformRules=platformRules;this.regions=regions;}
    public Rule draft(long team){var r=mapper.draft(team);return new Rule(r==null?Mode.UNKNOWN:Mode.SELECTED,r);}
    public Rule submitted(long submission){var r=mapper.submitted(submission);return new Rule(r==null?Mode.UNKNOWN:Mode.SELECTED,r);}
    public long require(long team,long region,String category){
        if(!"ESPORTS".equals(category))throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_GAME_REGION_DOMAIN_UNSUPPORTED","区服要求仅适用于电竞赛事");
        var platform=platforms.selected(team);if(platform==null)throw unavailable();
        platformRules.require(team,platform,category);
        var r=regions.selectionLock(platform,region);if(r==null || !r.enabled)throw unavailable();
        return platform;
    }
    public void requireDraft(long team,String category){var r=mapper.selected(team);if(r!=null)require(team,r,category);}
    public boolean available(long submission,String category){
        var r=mapper.submitted(submission);if(r==null)return true;
        var p=platforms.submitted(submission);
        if(!"ESPORTS".equals(category) || p==null || !p.id().equals(r.platformId()) || !platformRules.available(submission,category))return false;
        var current=regions.selectionLock(Long.parseLong(p.id()),Long.parseLong(r.id()));
        return current!=null && current.enabled;
    }
    private static ApiException unavailable(){return new ApiException(HttpStatus.CONFLICT,"TEAM_GAME_REGION_UNAVAILABLE","请先选择启用的团队游戏平台，并核对区服归属及启用状态");}
}
