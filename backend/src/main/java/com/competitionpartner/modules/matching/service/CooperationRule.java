package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.team.dto.PositionCooperationDtos.Mode;

/** Explicit declarations only; neither legacy HYBRID nor missing authorization implies consent. */
public final class CooperationRule {
    private CooperationRule() {}
    public static HardState evaluate(Mode required,com.competitionpartner.modules.user.dto.PersonalCooperationDtos.Mode accepted) {
        if(required==null || required==Mode.UNKNOWN || accepted==null || accepted==com.competitionpartner.modules.user.dto.PersonalCooperationDtos.Mode.UNKNOWN)return HardState.UNKNOWN;
        boolean online=accepted==com.competitionpartner.modules.user.dto.PersonalCooperationDtos.Mode.ONLINE_ONLY || accepted==com.competitionpartner.modules.user.dto.PersonalCooperationDtos.Mode.BOTH_ACCEPTED;
        boolean offline=accepted==com.competitionpartner.modules.user.dto.PersonalCooperationDtos.Mode.OFFLINE_ONLY || accepted==com.competitionpartner.modules.user.dto.PersonalCooperationDtos.Mode.BOTH_ACCEPTED;
        boolean matches=switch(required){case ONLINE_ONLY->online;case OFFLINE_ONLY->offline;case BOTH_REQUIRED->online&&offline;case EITHER->online||offline;case UNKNOWN->false;};
        return matches?HardState.PASS:HardState.FAIL;
    }
}
