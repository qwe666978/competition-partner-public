package com.competitionpartner.modules.review.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.mapper.PublicResumeMapper;
import com.competitionpartner.modules.review.dto.ReviewSummaryDtos.*;
import com.competitionpartner.modules.review.mapper.*;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ReviewSummaryService {
    private final PublicResumeMapper profiles;
    private final ReviewSummaryMapper summary;
    private final ReviewSharingMapper sharing;
    private final ReviewStorageMapper reviews;
    private final UserBlockMapper users;
    private final Clock clock;
    private final boolean available;

    public ReviewSummaryService(PublicResumeMapper profiles,ReviewSummaryMapper summary,ReviewSharingMapper sharing,
            ReviewStorageMapper reviews,UserBlockMapper users,Clock clock,
            @Value("${app.review-score-sharing.enabled:false}") boolean shareEnabled,
            @Value("${app.private-reviews.enabled:false}") boolean privateEnabled){
        this.profiles=profiles;this.summary=summary;this.sharing=sharing;this.reviews=reviews;
        this.users=users;this.clock=clock;this.available=shareEnabled && privateEnabled;
    }

    private boolean lockAdult(long actor){
        if(!available)throw missing();
        var user=users.lockUser(actor);
        if(user==null || !"ACTIVE".equals(user.status()))throw missing();
        return "ADULT".equals(user.ageBand());
    }
    private boolean allowed(ReviewSummaryMapper.Grant record,long source,long eligibility) {
        return record!=null && record.enabled() && record.source()==source && record.eligibilityVersion()==eligibility;
    }
    public Setting author(long actor,long team,long target){
        boolean adult=lockAdult(actor);
        if(team<1 || target==actor || reviews.exists(team,actor,target)==0) throw missing();
        var grant=summary.author(actor,team,target);
        var source=sharing.read(team,actor,target);
        long revision=source==null?0:source.version();
        boolean can=adult && source!=null && source.allowScores();
        return new Setting(grant==null?0:grant.version(),revision,
            can && allowed(grant,revision,profiles.user(actor).eligibilityVersion()),can);
    }
    public Setting owner(long actor){
        boolean adult=lockAdult(actor);
        var profile=profiles.profile(actor);
        var grant=summary.owner(actor);
        long eligibility=profiles.user(actor).eligibilityVersion();
        boolean can=adult && profile!=null && profile.enabled() && profile.eligibilityVersion()==eligibility;
        return new Setting(grant==null?0:grant.version(),profile==null?0:profile.version(),
            can && allowed(grant,profile.generation(),eligibility),can);
    }
    private static void check(Setting old,Consent consent){
        if(old.version()!=consent.expectedVersion() || old.sourceVersion()!=consent.expectedSourceVersion()
              || old.version()>=9007199254740991L || consent.enabled() && !old.available())
            throw new ApiException(HttpStatus.CONFLICT,"SUMMARY_CHANGED","授权或前置条件已变化，请重新读取");
    }
    public Setting saveAuthor(long actor,long team,long target,Consent body){
        var before=author(actor,team,target);
        check(before,body);
        summary.setAuthor(actor,team,target,before.version()+1,body.enabled(),before.sourceVersion(),
            profiles.user(actor).eligibilityVersion(),clock.instant());
        return author(actor,team,target);
    }
    public Setting saveOwner(long actor,Consent body){
        var before=owner(actor);
        check(before,body);
        var profile=profiles.profile(actor);
        summary.setOwner(actor,before.version()+1,body.enabled(),profile==null?0:profile.generation(),
            profiles.user(actor).eligibilityVersion(),clock.instant());
        return owner(actor);
    }

    /** 调用者已锁定公开页所有者并核对公开资格；无授权时甚至不读取评分。 */
    @Transactional(propagation=Propagation.MANDATORY)
    public Summary visible(long owner,PublicResumeMapper.Profile profile){
        if(!available || !profile.enabled() || !allowed(summary.owner(owner),profile.generation(),profile.eligibilityVersion())) return null;
        var rows=summary.means(owner,clock.instant());
        if(rows.size()!=5 || rows.stream().anyMatch(v->v.teams()<2 || v.reviewers()<3)) return Summary.insufficient();
        var sample=rows.get(0);
        return new Summary("AVAILABLE",sample.reviewers(),sample.teams(),sample.samples(),
            rows.stream().map(v->new Mean(v.dimension(),v.average())).toList());
    }
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可用的评价汇总设置");}
}
