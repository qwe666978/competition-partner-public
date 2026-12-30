package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.MatchingCooperationMapper;
import com.competitionpartner.modules.team.mapper.PositionCooperationMapper;
import com.competitionpartner.modules.team.dto.PositionCooperationDtos.Mode;
import java.math.BigDecimal;
import java.util.EnumSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class CooperationMatchingService {
    private final PositionCooperationMapper positions;
    private final MatchingCooperationMapper personal;
    public CooperationMatchingService(PositionCooperationMapper positions,MatchingCooperationMapper personal){this.positions=positions;this.personal=personal;}
    /** Caller already checked current account/age, source, position, blocks and membership in this RR transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public HardCheck check(long actor,long submission,long position){
        return check(actor,submission,position,true);
    }
    public HardCheck check(long actor,long submission,long position,boolean allowPrivate){
        var required=positions.submitted(submission,position);
        if(required==null || required==Mode.UNKNOWN || !allowPrivate || !Boolean.TRUE.equals(personal.permitted(actor)))return new HardCheck("COOPERATION_MODE",HardState.UNKNOWN);
        return new HardCheck("COOPERATION_MODE",CooperationRule.evaluate(required,personal.authorizedMode(actor)));
    }

    /** Online-only L first increment; never a city/venue score or a public summary. */
    @Transactional(propagation=Propagation.MANDATORY)
    public BigDecimal onlineLocation(long actor,long submission,long position,Domain domain){
        if(!EnumSet.of(Domain.ACADEMIC,Domain.TECHNOLOGY,Domain.ENTREPRENEURSHIP,Domain.ARTS).contains(domain))return null;
        if(positions.submitted(submission,position)!=Mode.ONLINE_ONLY || !Boolean.TRUE.equals(personal.permitted(actor)))return null;
        return CooperationRule.evaluate(Mode.ONLINE_ONLY,personal.authorizedMode(actor))==HardState.PASS?BigDecimal.ONE:null;
    }
}
