package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.GameCatalogMapper;
import com.competitionpartner.modules.team.mapper.TeamGameMapper;
import com.competitionpartner.modules.user.dto.PersonalGameDtos.Mode;
import com.competitionpartner.modules.user.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Self-only game hard check. The surrounding repeatable-read transaction fixes all facts. */
@Service
public class GameMatchingService {
    private final GameConsentMapper consents;
    private final PersonalGameMapper profiles;
    private final TeamGameMapper teams;
    private final GameCatalogMapper games;

    public GameMatchingService(GameConsentMapper consents, PersonalGameMapper profiles,
            TeamGameMapper teams, GameCatalogMapper games) {
        this.consents=consents; this.profiles=profiles; this.teams=teams; this.games=games;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public HardCheck check(long actor, long submission) {
        var required=teams.submitted(submission);
        if(required==null) return result(HardState.UNKNOWN);
        var current=games.find(Long.parseLong(required.id()));
        if(current==null || !current.enabled) return result(HardState.UNKNOWN);
        // Private intent is never loaded before its separate, current authorization.
        if(consents.permitted(actor)!=1) return result(HardState.UNKNOWN);
        var profile=profiles.find(actor);
        if(profile==null || profile.mode()==Mode.UNKNOWN) return result(HardState.UNKNOWN);
        if(profile.mode()==Mode.NONE) return result(HardState.FAIL);
        var selected=profiles.choices(actor);
        if(selected.isEmpty() || selected.stream().anyMatch(game->!game.enabled())) return result(HardState.UNKNOWN);
        return result(selected.stream().anyMatch(game->game.id().equals(required.id())) ? HardState.PASS : HardState.FAIL);
    }

    private static HardCheck result(HardState state) { return new HardCheck("ESPORT_GAME",state); }
}
