package com.competitionpartner;
import com.competitionpartner.modules.matching.service.LocationRule;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.team.dto.PositionLocationDtos.Mode;
import java.util.Set;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LocationRuleTest {
 @Test void unknownNeverBecomesUnrestricted(){for(var p:com.competitionpartner.modules.user.dto.PersonalLocationDtos.Mode.values())assertEquals(HardState.UNKNOWN,LocationRule.evaluate(Mode.UNKNOWN,Set.of(),true,p,Set.of(1L),true));}
 @Test void unrestrictedRoleDoesNotNeedPrivateData(){assertEquals(HardState.PASS,LocationRule.evaluate(Mode.ANY_CITY,null,false,null,null,false));}
 @Test void allPersonalStatesHaveExplicitMeaning(){var states=com.competitionpartner.modules.user.dto.PersonalLocationDtos.Mode.values();for(var p:states)assertEquals(p.name().equals("UNKNOWN")?HardState.UNKNOWN:HardState.PASS,LocationRule.evaluate(Mode.SELECTED_CITIES,Set.of(1L,2L),true,p,Set.of(2L,3L),true));}
 @Test void anyIntersectionPassesDisjointFails(){var p=com.competitionpartner.modules.user.dto.PersonalLocationDtos.Mode.SELECTED_CITIES;assertEquals(HardState.PASS,LocationRule.evaluate(Mode.SELECTED_CITIES,Set.of(1L,2L),true,p,Set.of(2L,3L),true));assertEquals(HardState.FAIL,LocationRule.evaluate(Mode.SELECTED_CITIES,Set.of(1L),true,p,Set.of(3L),true));}
 @Test void disabledOnEitherSideIsUnknownEvenWithIntersection(){var p=com.competitionpartner.modules.user.dto.PersonalLocationDtos.Mode.SELECTED_CITIES;assertEquals(HardState.UNKNOWN,LocationRule.evaluate(Mode.SELECTED_CITIES,Set.of(1L),false,p,Set.of(1L),true));assertEquals(HardState.UNKNOWN,LocationRule.evaluate(Mode.SELECTED_CITIES,Set.of(1L),true,p,Set.of(1L),false));}
 @Test void missingOrInvalidCollectionsAreUnknown(){var p=com.competitionpartner.modules.user.dto.PersonalLocationDtos.Mode.SELECTED_CITIES;assertEquals(HardState.UNKNOWN,LocationRule.evaluate(Mode.SELECTED_CITIES,Set.of(),true,p,Set.of(1L),true));assertEquals(HardState.UNKNOWN,LocationRule.evaluate(Mode.SELECTED_CITIES,Set.of(1L),true,p,Set.of(),true));}
}
