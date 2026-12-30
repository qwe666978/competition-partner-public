package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.SportVenueMatchMapper;
import com.competitionpartner.modules.user.mapper.SportVenueConsentMapper;
import com.competitionpartner.modules.user.dto.PersonalSportVenueDtos.Mode;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Self-only within the consistent read transaction. No outward venue facts or scores. */
@Service
public class SportVenueMatchingService {
    private final SportVenueMatchMapper facts;
    private final SportVenueConsentMapper consents;
    public SportVenueMatchingService(SportVenueMatchMapper facts,SportVenueConsentMapper consents){this.facts=facts;this.consents=consents;}
    public HardCheck check(long actor,long submission,HardState project) {
        return check(actor,submission,project,true);
    }
    public HardCheck check(long actor,long submission,HardState project,boolean allowPrivate) {
        return new HardCheck("SPORT_VENUE",assess(actor,submission,project,allowPrivate).state());
    }

    /** Internal feature only, after the caller has ruled out every known hard failure. */
    @Transactional(propagation=Propagation.MANDATORY)
    public BigDecimal coverage(long actor,long submission,HardState project) {
        return coverage(actor,submission,project,true);
    }
    public BigDecimal coverage(long actor,long submission,HardState project,boolean allowPrivate){
        var assessed=assess(actor,submission,project,allowPrivate);
        return assessed.state()==HardState.PASS
            ?MatchingFeatures.venueCoverage(assessed.personal(),assessed.required()):null;
    }

    // Reuses hard-check authorization, frozen source and disabled-reference rules, not a wider profile query.
    private Assessment assess(long actor,long submission,HardState project,boolean allowPrivate) {
        Long city=facts.teamCity(submission);
        if(city==null || project!=HardState.PASS || !Boolean.TRUE.equals(facts.cityEnabled(city)))return unavailable(HardState.UNKNOWN);
        var required=facts.teamVenues(submission,city);
        if(!available(required) || !allowPrivate || consents.permitted(actor)!=1)return unavailable(HardState.UNKNOWN);
        var mode=facts.personalMode(actor,city);
        if(mode==null || mode==Mode.UNKNOWN)return unavailable(HardState.UNKNOWN);
        if(mode==Mode.NONE)return unavailable(HardState.FAIL);
        if(mode!=Mode.SELECTED)return unavailable(HardState.UNKNOWN);
        var personal=facts.personalVenues(actor,city);
        if(!available(personal))return unavailable(HardState.UNKNOWN);
        var wanted=ids(required);var reachable=ids(personal);
        boolean overlap=reachable.stream().anyMatch(wanted::contains);
        return new Assessment(overlap?HardState.PASS:HardState.FAIL,reachable,wanted);
    }
    private static boolean available(List<SportVenueMatchMapper.Venue> venues) {
        return venues!=null && !venues.isEmpty() && venues.size()<=5 && venues.stream().allMatch(v->v.id()>0 && v.enabled())
            && venues.stream().map(SportVenueMatchMapper.Venue::id).distinct().count()==venues.size();
    }
    private record Assessment(HardState state,Set<String> personal,Set<String> required) {}
    private static Assessment unavailable(HardState state){return new Assessment(state,Set.of(),Set.of());}
    private static Set<String> ids(List<SportVenueMatchMapper.Venue> venues){
        return venues.stream().map(v->Long.toString(v.id())).collect(Collectors.toUnmodifiableSet());
    }
}
