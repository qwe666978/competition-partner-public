package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.mapper.GamePlatformMapper;
import com.competitionpartner.modules.team.dto.TeamGamePlatformDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class TeamGamePlatformRules {
    private final TeamGamePlatformMapper mapper;
    private final TeamGameMapper games;
    private final TeamGameRules gameRules;
    private final GamePlatformMapper platforms;
    public TeamGamePlatformRules(TeamGamePlatformMapper mapper,TeamGameMapper games,TeamGameRules gameRules,GamePlatformMapper platforms) {
        this.mapper=mapper;this.games=games;this.gameRules=gameRules;this.platforms=platforms;
    }
    public Rule draft(long team){var p=mapper.draft(team);return new Rule(p==null?Mode.UNKNOWN:Mode.SELECTED,p);}
    public Rule submitted(long submission){var p=mapper.submitted(submission);return new Rule(p==null?Mode.UNKNOWN:Mode.SELECTED,p);}
    public long require(long team,long platform,String category){
        if(!"ESPORTS".equals(category))throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_GAME_PLATFORM_DOMAIN_UNSUPPORTED","平台要求仅适用于电竞赛事");
        var game=games.selected(team);if(game==null)throw unavailable();
        gameRules.require(game,category);
        var p=platforms.selectionLock(game,platform);if(p==null || !p.enabled)throw unavailable();
        return game;
    }
    public void requireDraft(long team,String category){var p=mapper.selected(team);if(p!=null)require(team,p,category);}
    public boolean available(long submission,String category){
        var p=mapper.submitted(submission);if(p==null)return true;
        var g=games.submitted(submission);
        if(!"ESPORTS".equals(category) || g==null || !g.id().equals(p.gameId()))return false;
        try{gameRules.require(Long.parseLong(p.gameId()),category);}catch(ApiException ex){return false;}
        var current=platforms.selectionLock(Long.parseLong(p.gameId()),Long.parseLong(p.id()));
        return current!=null && current.enabled;
    }
    private static ApiException unavailable(){return new ApiException(HttpStatus.CONFLICT,"TEAM_GAME_PLATFORM_UNAVAILABLE","请先选择启用的团队游戏，并核对平台属于该游戏且已启用");}
}
