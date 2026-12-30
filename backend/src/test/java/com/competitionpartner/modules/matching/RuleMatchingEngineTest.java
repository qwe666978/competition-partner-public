package com.competitionpartner.modules.matching;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.service.RuleMatchingEngine;
import java.math.*;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class RuleMatchingEngineTest {
    private final RuleMatchingEngine engine=new RuleMatchingEngine();
    private static BigDecimal d(String value){return new BigDecimal(value);}
    private static List<HardCheck> pass(){return List.of(new HardCheck("ELIGIBILITY",HardState.PASS));}
    private static Input input(Domain domain,Map<Feature,BigDecimal> features){return new Input(domain,true,pass(),features);}
    @TestFactory Stream<DynamicTest> matchesAllFourteenIndependentDesignExamples() throws Exception {
        var file = getClass().getResourceAsStream("/matching-rule-v1-reference-cases.json");
        assertNotNull(file, "Missing matching test cases");
        final tools.jackson.databind.JsonNode rows;
        try (file) {
            rows = new ObjectMapper().readTree(file).get("cases");
        }
        assertEquals(14,rows.size());
        return IntStream.range(0,rows.size()).mapToObj(i->{var row=rows.get(i);return DynamicTest.dynamicTest(row.get("id").asText(),()->{
            var domain=switch(row.get("strategy").asText()){case "general"->Domain.TECHNOLOGY;case "sport"->Domain.SPORTS;case "esport"->Domain.ESPORTS;default->Domain.OTHER;};
            var features=new EnumMap<Feature,BigDecimal>(Feature.class);
            for(var feature:Feature.values()){var value=row.get("features").get(feature.code());if(value!=null)features.put(feature,value.isNull()?null:d(value.asText()));}
            var actual=engine.evaluate(new Input(domain,true,List.of(new HardCheck("SYNTHETIC_HARD",HardState.valueOf(row.get("hard").asText()))),features));
            assertEquals(row.get("group").asText(),actual.group().name());assertEquals(0,d(row.get("coverage").asText()).compareTo(actual.coverage()));
            if(row.get("score").isNull()){assertNull(actual.displayScore());assertNull(actual.rawScore());}
            else assertEquals(0,d(row.get("score").asText()).compareTo(actual.displayScore()));
        });});
    }
    @Test void fourCreativeDomainsUseSameWeightsWithoutSharingDomainIdentity(){
        for(var domain:List.of(Domain.ACADEMIC,Domain.TECHNOLOGY,Domain.ENTREPRENEURSHIP,Domain.ARTS)){
            var result=engine.evaluate(input(domain,Map.of(Feature.SKILL,BigDecimal.ONE,Feature.TIME,BigDecimal.ONE)));
            assertEquals(domain,result.domain());assertEquals(Group.RANKED,result.group());assertEquals(0,d("60").compareTo(result.rawScore()));
        }
    }
    @Test void changingOtherCandidatesCannotChangeAnEarlierScore(){
        var request=input(Domain.TECHNOLOGY,Map.of(Feature.SKILL,d(".8333333333333333333333333333333333"),Feature.TIME,d(".5")));
        var first=engine.evaluate(request);engine.evaluate(input(Domain.SPORTS,Map.of()));
        assertEquals(first,engine.evaluate(request));assertNotEquals(first.rawScore(),first.displayScore());
        assertEquals(0,d("41.67").compareTo(first.displayScore()));
    }
    @Test void roundsOnlyForDisplayAndDoesNotClampLowScores(){
        var result=engine.evaluate(input(Domain.TECHNOLOGY,Map.of(Feature.SKILL,d(".0001"),Feature.TIME,BigDecimal.ZERO)));
        assertEquals(0,d(".0035").compareTo(result.rawScore()));assertEquals(0,BigDecimal.ZERO.compareTo(result.displayScore()));
    }
    @Test void retainsAllMissingFeaturesAndDoesNotGiveZerosForUnknownValues(){
        var result=engine.evaluate(input(Domain.SPORTS,Map.of()));assertEquals(5,result.missing().size());
        assertTrue(result.parts().stream().allMatch(p->p.value()==null));assertNull(result.displayScore());
    }
    @Test void explanationsAreAtMostThreePositiveContributionsAndDeterministic(){
        var result=engine.evaluate(input(Domain.TECHNOLOGY,Map.of(Feature.SKILL,BigDecimal.ONE,Feature.TIME,BigDecimal.ONE,Feature.GOAL,BigDecimal.ONE,Feature.EXPERIENCE,BigDecimal.ONE,Feature.LOCATION,BigDecimal.ONE,Feature.PREFERENCE,BigDecimal.ONE)));
        assertEquals(List.of(Feature.SKILL,Feature.TIME,Feature.GOAL),result.supportingReasons());
        assertEquals("rule-v1",result.ruleVersion());
    }
    @Test void hardFailureWinsOverUnknownAndNeverReturnsSupportingReasons(){
        var result=engine.evaluate(new Input(Domain.TECHNOLOGY,true,List.of(new HardCheck("A",HardState.UNKNOWN),new HardCheck("B",HardState.FAIL)),Map.of(Feature.SKILL,BigDecimal.ONE,Feature.TIME,BigDecimal.ONE)));
        assertEquals(Group.EXCLUDED,result.group());assertNull(result.rawScore());assertTrue(result.supportingReasons().isEmpty());
    }
    @Test void supportedFlagDoesNotPretendAnUnimplementedDomainIsReady(){
        var result=engine.evaluate(new Input(Domain.SPORTS,false,pass(),Map.of(Feature.TIME,BigDecimal.ONE)));
        assertEquals(Group.DOMAIN_UNSUPPORTED,result.group());assertNull(result.displayScore());
    }
    @Test void inputAndResultCollectionsAreImmutableAndDetached(){
        var features=new EnumMap<Feature,BigDecimal>(Feature.class);features.put(Feature.SKILL,null);
        var checks=new ArrayList<>(pass());var request=new Input(Domain.TECHNOLOGY,true,checks,features);
        features.put(Feature.SKILL,BigDecimal.ONE);checks.clear();var result=engine.evaluate(request);
        assertNull(request.features().get(Feature.SKILL));assertEquals(1,request.hardChecks().size());
        assertThrows(UnsupportedOperationException.class,()->request.features().clear());
        assertThrows(UnsupportedOperationException.class,()->result.parts().clear());
        assertThrows(UnsupportedOperationException.class,()->result.hardChecks().clear());
    }
    @Test void rejectsWrongDomainFeaturesAndOutOfRangeValues(){
        assertThrows(IllegalArgumentException.class,()->engine.evaluate(input(Domain.SPORTS,Map.of(Feature.SKILL,BigDecimal.ONE))));
        for(var value:List.of(d("-.01"),d("1.01")))assertThrows(IllegalArgumentException.class,()->input(Domain.TECHNOLOGY,Map.of(Feature.SKILL,value)));
    }
    @Test void refusesVacuousOrDuplicateHardEligibilityChecks(){
        assertThrows(IllegalArgumentException.class,()->new Input(Domain.TECHNOLOGY,true,List.of(),Map.of()));
        assertThrows(IllegalArgumentException.class,()->new Input(Domain.TECHNOLOGY,true,List.of(new HardCheck("A",HardState.PASS),new HardCheck("A",HardState.UNKNOWN)),Map.of()));
        assertThrows(IllegalArgumentException.class,()->new HardCheck("<script>",HardState.PASS));
        assertThrows(NullPointerException.class,()->new HardCheck("A",null));
    }
}
