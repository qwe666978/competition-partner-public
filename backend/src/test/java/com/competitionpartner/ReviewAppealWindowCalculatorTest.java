package com.competitionpartner;
import com.competitionpartner.modules.review.service.ReviewAppealWindowCalculator;
import java.time.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ReviewAppealWindowCalculatorTest {
    private final Instant first=Instant.parse("2026-11-01T08:00:00.123456Z"),close=first.plus(Duration.ofDays(14));
    @Test void noRecordHasNoInventedDatesOrSubmissionCapability(){var x=ReviewAppealWindowCalculator.evaluate(null,first);assertEquals("NOT_RECORDED",x.state());assertNull(x.firstDisplayedAt());assertNull(x.closesAt());assertFalse(x.submissionAvailable());}
    @Test void beforeStartIsNotOpen(){assertEquals("NOT_YET_OPEN",ReviewAppealWindowCalculator.evaluate(first,first.minusNanos(1)).state());}
    @Test void exactStartIsIncludedButSubmissionStillClosed(){var x=ReviewAppealWindowCalculator.evaluate(first,first);assertEquals("PERIOD_OPEN",x.state());assertEquals(close,x.closesAt());assertFalse(x.submissionAvailable());}
    @Test void nanosecondBeforeCloseIsIncluded(){assertEquals("PERIOD_OPEN",ReviewAppealWindowCalculator.evaluate(first,close.minusNanos(1)).state());}
    @Test void exactCloseIsExcluded(){assertEquals("PERIOD_CLOSED",ReviewAppealWindowCalculator.evaluate(first,close).state());}
    @Test void durationIsFourteenRealDaysAcrossTimeZoneTransitions(){var x=ReviewAppealWindowCalculator.evaluate(Instant.parse("2026-10-25T00:00:00Z"),first);assertEquals(Duration.ofHours(336),Duration.between(x.firstDisplayedAt(),x.closesAt()));}
}
