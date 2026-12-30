package com.competitionpartner;

import com.competitionpartner.modules.matching.domain.RuleMatch.Group;
import com.competitionpartner.modules.matching.service.RecommendationOrdering.*;
import com.competitionpartner.modules.matching.service.RecommendationOrdering;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RecommendationOrderingTest {
    private final Instant first=Instant.parse("2026-01-01T00:00:00Z"),later=first.plusSeconds(60);
    private Key key(Group group,String score,long id,Instant verified,Instant published,Instant deadline) {
        return new Key(group,score==null?null:new BigDecimal(score),verified,published,deadline,id,1);
    }
    @Test void unknownAndMissingNeverReceiveInventedScores() {
        for(var group:List.of(Group.NEEDS_CONFIRMATION,Group.INSUFFICIENT_PROFILE,Group.EXCLUDED,Group.DOMAIN_UNSUPPORTED))
            assertThrows(IllegalArgumentException.class,()->key(group,"90",1,first,first,later));
        assertThrows(IllegalArgumentException.class,()->key(Group.RANKED,null,1,first,first,later));
        assertThrows(IllegalArgumentException.class,()->key(Group.RANKED,"100.01",1,first,first,later));
    }
    @Test void genuineZeroIsRankedWithoutFloorAndBeforeUnknownResults() {
        var zero=key(Group.RANKED,"0",3,first,first,later);
        var unknown=key(Group.NEEDS_CONFIRMATION,null,1,later,later,later);
        var missing=key(Group.INSUFFICIENT_PROFILE,null,2,later,later,later);
        var list=new ArrayList<>(List.of(unknown,missing,zero));list.sort(RecommendationOrdering.comparator(Sort.SCORE_DESC));
        assertEquals(List.of(zero,missing,unknown),list);
    }
    @Test void scoreTiesUseVerificationThenPublicationThenStableIds() {
        var a=key(Group.RANKED,"68",4,first,later,later);
        var b=key(Group.RANKED,"68",3,later,first,later);
        var c=key(Group.RANKED,"68",2,later,later,later);
        var d=key(Group.RANKED,"68",1,later,later,later);
        var list=new ArrayList<>(List.of(a,b,c,d));list.sort(RecommendationOrdering.comparator(Sort.SCORE_DESC));
        assertEquals(List.of(d,c,b,a),list);
    }
    @Test void ordinaryDeadlineOrderingDoesNotSortByCompatibility() {
        var high=key(Group.RANKED,"99",1,later,later,later);
        var low=key(Group.RANKED,"5",2,first,first,first);
        var list=new ArrayList<>(List.of(high,low));list.sort(RecommendationOrdering.comparator(Sort.DEADLINE_ASC));
        assertEquals(List.of(low,high),list);
    }
    @Test void addingOtherCandidatesDoesNotChangeOriginalScoresOrPairOrder() {
        var a=key(Group.RANKED,"68",1,first,first,later);
        var b=key(Group.RANKED,"40",2,later,later,later);
        var other=key(Group.RANKED,"100",3,later,later,later);
        var list=new ArrayList<>(List.of(b,other,a));list.sort(RecommendationOrdering.comparator(Sort.SCORE_DESC));
        assertEquals(List.of(other,a,b),list);assertEquals(new BigDecimal("68"),a.score());
    }
    @Test void stablePositionBreaksRemainingTiesAndNullDatesComeLast() {
        var a=new Key(Group.RANKED,BigDecimal.TEN,first,first,later,1,1);
        var b=new Key(Group.RANKED,BigDecimal.TEN,first,first,later,1,2);
        var c=key(Group.RANKED,"10",2,null,null,null);
        var list=new ArrayList<>(List.of(c,b,a));list.sort(RecommendationOrdering.comparator(Sort.SCORE_DESC));
        assertEquals(List.of(a,b,c),list);
    }
}
