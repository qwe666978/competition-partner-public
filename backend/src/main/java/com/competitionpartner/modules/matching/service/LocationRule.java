package com.competitionpartner.modules.matching.service;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.team.dto.PositionLocationDtos.Mode;
import java.util.Set;

/** City-set compatibility only. No residence, distance, venue or probability inference. */
public final class LocationRule {
    private LocationRule() {}
    public static HardState evaluate(Mode required,Set<Long> needed,boolean neededEnabled,
            com.competitionpartner.modules.user.dto.PersonalLocationDtos.Mode personal,Set<Long> accepted,boolean acceptedEnabled){
        if(required==null || required==Mode.UNKNOWN)return HardState.UNKNOWN;
        if(required==Mode.ANY_CITY)return HardState.PASS;
        if(needed==null || needed.isEmpty() || needed.size()>5 || !neededEnabled || personal==null)return HardState.UNKNOWN;
        return switch(personal){
            case UNKNOWN -> HardState.UNKNOWN;
            case ANY_CITY -> HardState.PASS;
            case SELECTED_CITIES -> accepted==null || accepted.isEmpty() || accepted.size()>5 || !acceptedEnabled ? HardState.UNKNOWN : accepted.stream().anyMatch(needed::contains)?HardState.PASS:HardState.FAIL;
        };
    }
}
