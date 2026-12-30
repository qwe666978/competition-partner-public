package com.competitionpartner.modules.review.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.review.dto.ReviewAppealWindowView;
import com.competitionpartner.modules.review.mapper.*;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ReviewDisclosureService {
    private final AccountService accounts;
    private final CooperationWindowMapper windows;
    private final ReviewDisclosureMapper disclosures;
    private final Clock clock;
    private final boolean enabled;
    private final boolean appealEnabled;
    private final ReviewAppealMapper appeals;
    public ReviewDisclosureService(AccountService accounts,CooperationWindowMapper windows,ReviewDisclosureMapper disclosures,Clock clock,ReviewAppealMapper appeals,
        @Value("${app.private-reviews.enabled:false}") boolean privateEnabled,
        @Value("${app.review-score-sharing.enabled:false}") boolean sharingEnabled,
        @Value("${app.review-disclosure.enabled:false}") boolean disclosureEnabled,@Value("${app.review-appeals.enabled:false}") boolean appealEnabled){
        this.accounts=accounts;this.windows=windows;this.disclosures=disclosures;this.clock=clock;
        this.enabled=privateEnabled && sharingEnabled && disclosureEnabled;
        this.appeals=appeals;this.appealEnabled=appealEnabled;
    }
    public boolean enabled(){return enabled;}
    /** Called only after the received-score predicate and complete-score validation, in its lock transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void record(long recipient,long team,long author){
        if(!enabled)throw missing();
        disclosures.record(team,author,recipient,clock.instant().truncatedTo(ChronoUnit.MICROS));
        if(disclosures.read(team,author,recipient)==null)throw new IllegalStateException("Disclosure was not persisted");
    }
    @Transactional(readOnly=true,isolation=Isolation.READ_COMMITTED)
    public ReviewAppealWindowView window(long actor,long team,long author){
        if(!enabled)throw missing();
        accounts.me(actor);
        if(actor==author)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","不能查询本人对本人的评价窗口");
        if(windows.history(team,actor).isEmpty() || windows.history(team,author).isEmpty())throw missing();
        var row=disclosures.read(team,author,actor);
        if(row!=null && !ReviewAppealWindowCalculator.POLICY.equals(row.policyVersion()))throw new IllegalStateException("Unknown disclosure policy");
        var view=ReviewAppealWindowCalculator.evaluate(row==null?null:row.firstDisplayedAt(),clock.instant());
        boolean available=appealEnabled && "PERIOD_OPEN".equals(view.state()) && appeals.exists(team,author,actor)==0;
        return new ReviewAppealWindowView(view.state(),view.policyVersion(),view.firstDisplayedAt(),view.closesAt(),available);
    }
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问的申诉时间窗");}
}
