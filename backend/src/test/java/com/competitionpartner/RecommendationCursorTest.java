package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.service.RecommendationCursor;
import com.competitionpartner.modules.matching.service.RecommendationCursor.State;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RecommendationCursorTest {
    private final Instant time=Instant.parse("2026-12-18T12:00:00Z");
    private final String request="a".repeat(64),result="b".repeat(64);
    @Test void roundTripKeepsTheOriginalCalculationTime() {
        var state=new State(20,time,request,result);
        assertEquals(state,RecommendationCursor.decode(RecommendationCursor.encode(state),time.plusSeconds(299),request));
    }
    @Test void deadlineIsExclusiveAndFutureTimesAreRejected() {
        var token=RecommendationCursor.encode(new State(20,time,request,result));
        assertEquals(409,assertThrows(ApiException.class,()->RecommendationCursor.decode(token,time.plusSeconds(300),request)).status().value());
        assertThrows(ApiException.class,()->RecommendationCursor.decode(token,time.minusSeconds(1),request));
    }
    @Test void aCursorCannotBeReboundToOtherFiltersOrAccounts() {
        var token=RecommendationCursor.encode(new State(20,time,request,result));
        assertEquals(400,assertThrows(ApiException.class,()->RecommendationCursor.decode(token,time,"c".repeat(64))).status().value());
    }
    @Test void changedAuthorizedResultsRequireExplicitRefresh() {
        var state=new State(20,time,request,result);
        RecommendationCursor.requireSameResult(state,result);
        assertEquals(409,assertThrows(ApiException.class,()->RecommendationCursor.requireSameResult(state,"c".repeat(64))).status().value());
    }
    @Test void invalidOffsetsAndNoncanonicalTokensAreRejected() {
        for(int offset:new int[]{-1,0,500,501})assertThrows(ApiException.class,()->RecommendationCursor.encode(new State(offset,time,request,result)));
        for(String text:new String[]{"", "not-a-cursor", "=", "A".repeat(513)})
            assertThrows(ApiException.class,()->RecommendationCursor.decode(text,time,request));
    }
}
