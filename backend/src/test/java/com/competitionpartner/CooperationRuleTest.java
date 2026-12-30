package com.competitionpartner;
import com.competitionpartner.modules.matching.service.CooperationRule;
import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.team.dto.PositionCooperationDtos.Mode;
import org.junit.jupiter.api.*;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
class CooperationRuleTest {
    @TestFactory Stream<DynamicTest> explicitMatrix(){
        var personal=com.competitionpartner.modules.user.dto.PersonalCooperationDtos.Mode.values();
        HardState[][] expected={
            {HardState.UNKNOWN,HardState.UNKNOWN,HardState.UNKNOWN,HardState.UNKNOWN},
            {HardState.UNKNOWN,HardState.PASS,HardState.FAIL,HardState.PASS},
            {HardState.UNKNOWN,HardState.FAIL,HardState.PASS,HardState.PASS},
            {HardState.UNKNOWN,HardState.FAIL,HardState.FAIL,HardState.PASS},
            {HardState.UNKNOWN,HardState.PASS,HardState.PASS,HardState.PASS}};
        return Stream.of(Mode.values()).flatMap(r->Stream.of(personal).map(p->DynamicTest.dynamicTest(r+" / "+p,()->assertEquals(expected[r.ordinal()][p.ordinal()],CooperationRule.evaluate(r,p)))));
    }
    @Test void absentDeclarationsNeverBecomeUnrestricted(){assertEquals(HardState.UNKNOWN,CooperationRule.evaluate(null,null));}
}
