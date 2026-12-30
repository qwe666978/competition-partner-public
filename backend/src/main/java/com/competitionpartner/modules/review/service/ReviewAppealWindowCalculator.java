package com.competitionpartner.modules.review.service;

import com.competitionpartner.modules.review.dto.ReviewAppealWindowView;
import java.time.*;
import java.util.Objects;

/** Date information only; no appeal submission capability is granted by this calculation. */
public final class ReviewAppealWindowCalculator {
    public static final String POLICY="REVIEW_APPEAL_WINDOW_V1";
    private ReviewAppealWindowCalculator() {}
    public static ReviewAppealWindowView evaluate(Instant first,Instant now){
        Objects.requireNonNull(now);
        if(first==null)return new ReviewAppealWindowView("NOT_RECORDED",POLICY,null,null,false);
        var closes=first.plus(Duration.ofDays(14));
        String state=now.isBefore(first)?"NOT_YET_OPEN":now.isBefore(closes)?"PERIOD_OPEN":"PERIOD_CLOSED";
        return new ReviewAppealWindowView(state,POLICY,first,closes,false);
    }
}
