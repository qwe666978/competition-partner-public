package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.team.mapper.TeamGameRegionMapper;
import com.competitionpartner.modules.user.dto.PersonalGameRegionDtos.Mode;
import com.competitionpartner.modules.user.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Private region intent is read only after parent checks and its own current consent. */
@Service
public class GameRegionMatchingService {
    private final TeamGameRegionMapper teams;
    private final PersonalGameRegionMapper profiles;
    private final GameRegionConsentMapper consents;
    public GameRegionMatchingService(TeamGameRegionMapper teams, PersonalGameRegionMapper profiles,
            GameRegionConsentMapper consents) {
        this.teams=teams;this.profiles=profiles;this.consents=consents;
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public HardCheck check(long actor,long submission,HardState game,HardState platform) {
        if(game!=HardState.PASS || platform!=HardState.PASS) return result(HardState.UNKNOWN);
        var required=teams.submitted(submission);
        if(required==null) return result(HardState.UNKNOWN);
        long parent=Long.parseLong(required.platformId());
        if(!profiles.matchingRequirementEnabled(parent,Long.parseLong(required.id()))) return result(HardState.UNKNOWN);
        if(consents.permitted(actor)!=1) return result(HardState.UNKNOWN);
        var profile=profiles.find(actor,parent);
        if(profile==null || profile.mode()==Mode.UNKNOWN) return result(HardState.UNKNOWN);
        if(profile.mode()==Mode.NONE) return result(HardState.FAIL);
        var choices=profiles.matchingChoices(actor,parent);
        if(choices.isEmpty() || choices.stream().anyMatch(c->!c.enabled())) return result(HardState.UNKNOWN);
        return result(choices.stream().anyMatch(c->c.id()==Long.parseLong(required.id())) ? HardState.PASS : HardState.FAIL);
    }
    private static HardCheck result(HardState state){return new HardCheck("ESPORT_REGION",state);}
}
