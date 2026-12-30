package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.TeamGameDtos.*;
import com.competitionpartner.modules.team.mapper.TeamGameMapper;
import com.competitionpartner.modules.matching.mapper.GameCatalogMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class TeamGameRules {
    private final TeamGameMapper mapper;
    private final GameCatalogMapper games;
    public TeamGameRules(TeamGameMapper mapper,GameCatalogMapper games){this.mapper=mapper;this.games=games;}
    public Rule draft(long team){var game=mapper.draft(team);return new Rule(game==null?Mode.UNKNOWN:Mode.SELECTED,game);}
    public Rule submitted(long submission){var game=mapper.submitted(submission);return new Rule(game==null?Mode.UNKNOWN:Mode.SELECTED,game);}
    public void requireDraft(long team,String category){var id=mapper.selected(team);if(id!=null)require(id,category);}
    public void require(long id,String category){
        if(!"ESPORTS".equals(category))throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_GAME_DOMAIN_UNSUPPORTED","游戏要求仅适用于电竞赛事");
        var game=games.selectionLock(id);
        if(game==null || !game.enabled)throw new ApiException(HttpStatus.CONFLICT,"TEAM_GAME_UNAVAILABLE","游戏已停用或不存在，请核对");
    }
    public boolean available(long submission,String category){
        var snapshot=mapper.submitted(submission);
        if(snapshot==null)return true;
        if(!"ESPORTS".equals(category))return false;
        var game=games.selectionLock(Long.parseLong(snapshot.id()));
        return game!=null && game.enabled;
    }
}
