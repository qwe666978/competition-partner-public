package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Self-only hard checks, within the caller's consistent read. Never read past a known exclusion. */
@Service
public class SportHardFilter {
    private final SportProjectMatchingService projects;
    private final SportVenueMatchingService venues;
    private final SportPositionMatchingService positions;
    private final SportLevelMatchingService levels;
    private final SportTimeMatchingService times;

    public SportHardFilter(SportProjectMatchingService projects,SportVenueMatchingService venues,
            SportPositionMatchingService positions,SportLevelMatchingService levels,SportTimeMatchingService times) {
        this.projects=projects;this.venues=venues;this.positions=positions;this.levels=levels;this.times=times;
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public List<HardCheck> check(long actor,long submission,long position,Instant now,
            Instant recruitmentClose,Instant registrationClose) {
        var checks=new ArrayList<HardCheck>();
        var project=projects.check(actor,submission);
        checks.add(project);
        // UNKNOWN continues: a later independently checkable condition may still exclude.
        add(checks,"SPORT_VENUE",()->venues.check(actor,submission,project.state()));
        add(checks,"SPORT_POSITION",()->positions.check(actor,submission,position,project.state()));
        add(checks,"SPORT_LEVEL",()->levels.check(actor,submission,position,project.state()));
        add(checks,"SPORT_TIME",()->times.check(actor,submission,position,project.state(),now,recruitmentClose,registrationClose));
        checks.add(new HardCheck("SPORTS_OTHER_CONDITIONS",HardState.UNKNOWN));
        checks.add(new HardCheck("OFFICIAL_ELIGIBILITY",HardState.UNKNOWN));
        return List.copyOf(checks);
    }

    public HardCheck recommendationProject(long actor,long submission,boolean allowPrivate){return projects.check(actor,submission,allowPrivate);}
    private static void add(List<HardCheck> checks,String code,Supplier<HardCheck> evaluate) {
        boolean excluded=checks.stream().anyMatch(c->c.state()==HardState.FAIL);
        // Skipped is unknown, never an invented pass, failure, or missing personal profile.
        checks.add(excluded?new HardCheck(code,HardState.UNKNOWN):evaluate.get());
    }
}
