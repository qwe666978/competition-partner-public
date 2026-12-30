package com.competitionpartner.modules.matching;

import com.competitionpartner.modules.matching.service.MatchingFeatures;
import com.competitionpartner.modules.matching.service.MatchingFeatures.SkillNeed;
import java.math.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MatchingFeaturesTest {
    private static BigDecimal d(String value){return new BigDecimal(value);}
    private static void equal(String expected,BigDecimal actual){assertEquals(0,d(expected).compareTo(actual));}
    @Test void skillsUseWeightedMarginalCoverageInsteadOfRawCandidateStrength(){
        var needs=List.of(new SkillNeed("a",4,2),new SkillNeed("b",2,1));
        equal(".5",MatchingFeatures.skillGain(needs,Map.of("a",2,"b",0),Map.of("a",3,"b",1)));
    }
    @Test void fullyCoveredTeamUsesCandidateAttainmentInsteadOfAutomaticPerfectScore(){
        equal(".5",MatchingFeatures.skillGain(List.of(new SkillNeed("a",4,2)),Map.of("a",5),Map.of("a",2)));
    }
    @Test void weakerCandidateHasKnownZeroGainAndLevelsAreCappedAtRequirement(){
        equal("0",MatchingFeatures.skillGain(List.of(new SkillNeed("a",3,1)),Map.of("a",2),Map.of("a",1)));
        equal("1",MatchingFeatures.skillGain(List.of(new SkillNeed("a",3,1)),Map.of("a",0),Map.of("a",5)));
    }
    @Test void unknownMemberCoverageOrCandidateSkillsCannotBeConvertedToZero(){
        var needs=List.of(new SkillNeed("a",4,2));
        assertNull(MatchingFeatures.skillGain(needs,Map.of(),Map.of("a",3)));
        assertNull(MatchingFeatures.skillGain(needs,Map.of("a",0),Map.of()));
        assertNull(MatchingFeatures.skillGain(List.of(),Map.of(),Map.of()));
    }
    @Test void rejectsDuplicateSkillsAndInvalidRequirementsOrLevels(){
        var need=new SkillNeed("a",3,1);
        assertThrows(IllegalArgumentException.class,()->MatchingFeatures.skillGain(List.of(need,need),Map.of(),Map.of()));
        assertThrows(IllegalArgumentException.class,()->new SkillNeed("a",0,1));
        assertThrows(IllegalArgumentException.class,()->new SkillNeed("a",3,11));
        assertThrows(IllegalArgumentException.class,()->MatchingFeatures.skillGain(List.of(need),Map.of("a",6),Map.of("a",1)));
    }
    @Test void jaccardDistinguishesDisjointFromUnknownAndEmpty(){
        equal(".5",MatchingFeatures.jaccard(Set.of("A"),Set.of("A","B")));
        equal("0",MatchingFeatures.jaccard(Set.of("A"),Set.of("B")));
        assertNull(MatchingFeatures.jaccard(null,Set.of("A")));assertNull(MatchingFeatures.jaccard(Set.of(),Set.of()));
        assertThrows(IllegalArgumentException.class,()->MatchingFeatures.jaccard(Set.of(" "),Set.of("A")));
    }
    @Test void venueCoverageUsesRequiredCountRatherThanJaccardUnion(){
        equal(".5",MatchingFeatures.venueCoverage(Set.of("A","C","D"),Set.of("A","B")));
        equal("0",MatchingFeatures.venueCoverage(Set.of("C"),Set.of("A")));
        assertNull(MatchingFeatures.venueCoverage(Set.of(),Set.of("A")));
        assertNull(MatchingFeatures.venueCoverage(Set.of("A"),Set.of()));
    }
    @Test void experienceDistinguishesKnownZeroUnknownAndExplicitlyUnlimited(){
        equal("0",MatchingFeatures.experience(0,3,false));equal(".5",MatchingFeatures.experience(1,2,false));
        equal("1",MatchingFeatures.experience(10,2,false));equal("1",MatchingFeatures.experience(null,null,true));
        assertNull(MatchingFeatures.experience(null,2,false));assertNull(MatchingFeatures.experience(2,null,false));
        assertThrows(IllegalArgumentException.class,()->MatchingFeatures.experience(1,0,false));
        assertThrows(IllegalArgumentException.class,()->MatchingFeatures.experience(1,2,true));
        assertThrows(IllegalArgumentException.class,()->MatchingFeatures.experience(-1,2,false));
    }
    @Test void timeRatioIsOnlyArithmeticNotAWeeklyTimezoneIntersection(){
        equal(".5",MatchingFeatures.timeRatio(d("2"),d("4")));equal("1",MatchingFeatures.timeRatio(d("9"),d("4")));
        equal("0",MatchingFeatures.timeRatio(BigDecimal.ZERO,d("4")));assertNull(MatchingFeatures.timeRatio(null,d("4")));
        assertThrows(IllegalArgumentException.class,()->MatchingFeatures.timeRatio(d("2"),BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class,()->MatchingFeatures.timeRatio(d("-1"),d("2")));
    }
    @Test void levelDistanceRequiresKnownSameScaleContextFromCaller(){
        equal(".75",MatchingFeatures.distance(d("3"),d("4"),d("4")));
        equal("0",MatchingFeatures.distance(d("0"),d("10"),d("4")));
        assertNull(MatchingFeatures.distance(null,d("4"),d("4")));
        assertThrows(IllegalArgumentException.class,()->MatchingFeatures.distance(d("1"),d("1"),BigDecimal.ZERO));
    }
}
