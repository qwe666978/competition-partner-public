package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.GamePlatformMapper;
import com.competitionpartner.modules.team.mapper.TeamGamePlatformMapper;
import com.competitionpartner.modules.user.dto.PersonalGamePlatformDtos.Mode;
import com.competitionpartner.modules.user.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Self-only platform check; private choices require their own current use consent. */
@Service
public class GamePlatformMatchingService {
    private final TeamGamePlatformMapper teams;
    private final GamePlatformMapper platforms;
    private final GamePlatformConsentMapper consents;
    private final PersonalGamePlatformMapper profiles;

    public GamePlatformMatchingService(TeamGamePlatformMapper teams, GamePlatformMapper platforms,
            GamePlatformConsentMapper consents, PersonalGamePlatformMapper profiles) {
        this.teams=teams; this.platforms=platforms; this.consents=consents; this.profiles=profiles;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public HardCheck check(long actor, long submission, HardState gameState) {
        // The game check has already verified the frozen game and current catalog state.
        if(gameState!=HardState.PASS) return result(HardState.UNKNOWN);
        var required=teams.submitted(submission);
        if(required==null) return result(HardState.UNKNOWN);
        long game=Long.parseLong(required.gameId());
        var current=platforms.find(game,Long.parseLong(required.id()));
        if(current==null || !current.enabled) return result(HardState.UNKNOWN);
        if(consents.permitted(actor)!=1) return result(HardState.UNKNOWN);
        var profile=profiles.find(actor,game);
        if(profile==null || profile.mode()==Mode.UNKNOWN) return result(HardState.UNKNOWN);
        if(profile.mode()==Mode.NONE) return result(HardState.FAIL);
        var selected=profiles.choices(actor,game);
        if(selected.isEmpty() || selected.stream().anyMatch(p->!p.enabled())) return result(HardState.UNKNOWN);
        return result(selected.stream().anyMatch(p->p.id().equals(required.id())) ? HardState.PASS : HardState.FAIL);
    }

    private static HardCheck result(HardState state) { return new HardCheck("ESPORT_PLATFORM",state); }
}
