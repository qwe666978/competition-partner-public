package com.competitionpartner.modules.review.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.review.dto.ReviewEligibilityView;
import com.competitionpartner.modules.review.mapper.CooperationWindowMapper;
import com.competitionpartner.modules.review.mapper.ReviewStorageMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.Clock;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Current P10 facts only. No submission endpoint or opposite-direction disclosure. */
@Service
public class ReviewEligibilityQueryService {
    @org.springframework.beans.factory.annotation.Value("${app.private-reviews.enabled:false}") private boolean submissionEnabled;
    private final AccountService accounts;
    private final CooperationWindowMapper windows;
    private final ReviewStorageMapper reviews;
    private final Clock clock;
    public ReviewEligibilityQueryService(AccountService accounts,CooperationWindowMapper windows,ReviewStorageMapper reviews,Clock clock){
        this.accounts=accounts;this.windows=windows;this.reviews=reviews;this.clock=clock;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ReviewEligibilityView read(long actor,long team,long target){
        accounts.me(actor);
        if(actor==target)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","不能评价本人");
        if(windows.history(team,actor).isEmpty() || windows.history(team,target).isEmpty())
            throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问的评分资格记录");
        var w=windows.read(team,Math.min(actor,target),Math.max(actor,target));
        if(w==null)return new ReviewEligibilityView("PREPARATION_REQUIRED","P10_V1",false,null,null,null);
        var now=clock.instant();
        String state=reviews.exists(team,actor,target)>0?"ALREADY_REVIEWED":now.isBefore(w.opensAt())?"COOLING_OFF":
            !now.isBefore(w.closesAt())?"WINDOW_EXPIRED":"ELIGIBLE";
        return new ReviewEligibilityView(state,w.policyVersion(),submissionEnabled && "ELIGIBLE".equals(state),w.terminationAt(),w.opensAt(),w.closesAt());
    }
}
