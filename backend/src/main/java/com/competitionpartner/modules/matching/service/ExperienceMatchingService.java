package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.Domain;
import com.competitionpartner.modules.matching.mapper.MatchingExperienceMapper;
import com.competitionpartner.modules.team.dto.PositionExperienceDtos.Mode;
import com.competitionpartner.modules.team.mapper.PositionExperienceMapper;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class ExperienceMatchingService {
    private final PositionExperienceMapper positions;
    private final MatchingExperienceMapper personal;

    public ExperienceMatchingService(PositionExperienceMapper positions,MatchingExperienceMapper personal) {
        this.positions=positions;
        this.personal=personal;
    }

    /** Internal only. Caller has checked current source, position and actor in one read-only RR transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public BigDecimal read(long actor,long submission,long position,Domain domain) {
        return read(actor,submission,position,domain,true);
    }
    public BigDecimal read(long actor,long submission,long position,Domain domain,boolean allowPrivate) {
        Objects.requireNonNull(domain);
        if(!EnumSet.of(Domain.ACADEMIC,Domain.TECHNOLOGY,Domain.ENTREPRENEURSHIP,Domain.ARTS).contains(domain))return null;
        var rule=positions.submitted(submission,position);
        if(rule==null)return null;
        if(rule.mode()==null || (rule.mode()==Mode.EXPECTED
                ? rule.expectedCount()==null || rule.expectedCount()<1 || rule.expectedCount()>20
                : rule.expectedCount()!=null))throw new IllegalArgumentException("Inconsistent frozen experience requirement");
        if(rule.mode()==Mode.UNKNOWN)return null;
        // A public, explicit unlimited requirement needs no personal experience data or grant.
        if(rule.mode()==Mode.UNLIMITED)return BigDecimal.ONE;
        if(!allowPrivate || !Boolean.TRUE.equals(personal.permitted(actor)))return null;
        var count=personal.currentCount(actor,domain.name());
        if(count==null)return null;
        if(count<0)throw new IllegalArgumentException("Invalid experience count");
        // Capping at the requirement preserves min(1,count/expected) without narrowing an unbounded SQL COUNT.
        return MatchingFeatures.experience((int)Math.min(count,rule.expectedCount().longValue()),rule.expectedCount(),false);
    }
}
