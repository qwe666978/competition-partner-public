package com.competitionpartner;

import com.competitionpartner.modules.review.domain.CooperationWindow;
import com.competitionpartner.modules.review.mapper.*;
import com.competitionpartner.modules.review.service.ReviewEligibilityQueryService;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReviewEligibilityQueryServiceTest {
    private final AccountService accounts=mock(AccountService.class);
    private final CooperationWindowMapper windows=mock(CooperationWindowMapper.class);
    private final ReviewStorageMapper reviews=mock(ReviewStorageMapper.class);
    private final Instant end=Instant.parse("2026-11-01T00:00:00Z"),open=end.plus(Duration.ofHours(48)),close=end.plus(Duration.ofDays(30));
    @BeforeEach void facts(){
        when(windows.history(anyLong(),anyLong())).thenReturn(List.of(new CooperationWindowMapper.Member(1,2,end.minus(Duration.ofDays(9)),end)));
        when(windows.read(11,1,2)).thenReturn(new CooperationWindow(11,21,1,2,31,32,41,end,null,"P10_V1",777600000000L,end.minus(Duration.ofDays(2)),end,open,close,1,open));
    }
    private String at(Instant now){var r=new ReviewEligibilityQueryService(accounts,windows,reviews,Clock.fixed(now,ZoneOffset.UTC)).read(1,11,2);assertFalse(r.submissionAvailable());return r.state();}
    @Test void oneNanosecondBeforeOpenIsCooling(){assertEquals("COOLING_OFF",at(open.minusNanos(1)));}
    @Test void exactOpenIsEligible(){assertEquals("ELIGIBLE",at(open));}
    @Test void oneNanosecondBeforeCloseIsEligible(){assertEquals("ELIGIBLE",at(close.minusNanos(1)));}
    @Test void exactCloseIsExpired(){assertEquals("WINDOW_EXPIRED",at(close));}
    @Test void duplicateWinsWithoutReadingOppositeScores(){when(reviews.exists(11,1,2)).thenReturn(1);assertEquals("ALREADY_REVIEWED",at(close));verify(reviews,never()).exists(11,2,1);verify(reviews,never()).scores(anyLong(),anyLong(),anyLong());}
}
