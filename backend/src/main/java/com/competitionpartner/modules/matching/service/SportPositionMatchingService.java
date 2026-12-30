package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import com.competitionpartner.modules.team.dto.PositionSportDtos.Mode;
import com.competitionpartner.modules.team.mapper.PositionSportMapper;
import com.competitionpartner.modules.team.mapper.TeamSportMapper;
import com.competitionpartner.modules.user.mapper.PersonalSportPositionMapper;
import com.competitionpartner.modules.user.mapper.SportPositionConsentMapper;
import java.util.HashSet;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Self-only preview transaction; no outward score or public display grant. */
@Service
public class SportPositionMatchingService {
    private final PositionSportMapper requirements;
    private final TeamSportMapper teams;
    private final SportCatalogMapper sports;
    private final SportPositionConsentMapper consents;
    private final PersonalSportPositionMapper profiles;
    public SportPositionMatchingService(PositionSportMapper requirements,TeamSportMapper teams,
            SportCatalogMapper sports,SportPositionConsentMapper consents,PersonalSportPositionMapper profiles) {
        this.requirements=requirements;this.teams=teams;this.sports=sports;this.consents=consents;this.profiles=profiles;
    }
    public HardCheck check(long actor,long submission,long position,HardState project) {
        return new HardCheck("SPORT_POSITION",assess(actor,submission,position,project,false).state());
    }

    /** Explicit unrestricted requirements need no private position data; selected ones require consent. */
    @Transactional(propagation=Propagation.MANDATORY)
    public BigDecimal compatibility(long actor,long submission,long position,HardState project) {
        if(project!=HardState.PASS)return null;
        var result=assess(actor,submission,position,project,true);
        if(result.state()==HardState.UNKNOWN || (result.hardRequired() && result.state()==HardState.FAIL))return null;
        return result.state()==HardState.PASS?BigDecimal.ONE:BigDecimal.ZERO;
    }

    public HardCheck recommendationCheck(long actor,long submission,long position,HardState project,boolean allowPrivate){return new HardCheck("SPORT_POSITION",assess(actor,submission,position,project,false,allowPrivate,true).state());}
    public BigDecimal recommendationFeature(long actor,long submission,long position,HardState project,boolean allowPrivate){
        if(project!=HardState.PASS)return null;var r=assess(actor,submission,position,project,true,allowPrivate,true);
        if(r.state()==HardState.UNKNOWN || (r.hardRequired() && r.state()==HardState.FAIL))return null;return r.state()==HardState.PASS?BigDecimal.ONE:BigDecimal.ZERO;
    }
    private Assessment assess(long actor,long submission,long position,HardState project,boolean feature){return assess(actor,submission,position,project,feature,true,false);}
    private Assessment assess(long actor,long submission,long position,HardState project,boolean feature,boolean allowPrivate,boolean recommendation) {
        var rule=requirements.submittedRule(submission,position);
        if(rule==null || rule.mode()==Mode.UNKNOWN)return unknown();
        var parent=teams.submitted(submission);
        if(parent==null || !parent.id().equals(Long.toString(rule.sportId())))return unknown();
        var sport=sports.find(rule.sportId());
        if(sport==null || !sport.enabled)return unknown();
        if(rule.mode()==Mode.ANY)return new Assessment(rule.hardRequired()?HardState.UNKNOWN:HardState.PASS,rule.hardRequired());
        if(rule.mode()!=Mode.SELECTED || (!feature && !rule.hardRequired() && !recommendation))return unknown();
        var selected=requirements.submittedItems(submission,position);
        if(selected.isEmpty() || selected.size()>5)return unknown();
        var wanted=new HashSet<Long>();
        for(var item:selected) {
            long id=Long.parseLong(item.id());
            if(id<=0 || !wanted.add(id))return unknown();
            var current=requirements.item(rule.sportId(),id);
            if(current==null || !current.enabled())return unknown();
        }
        if(recommendation && !feature && !rule.hardRequired())return new Assessment(HardState.PASS,false);
        // Check project and independent adult opt-in before reading private positions.
        if(!allowPrivate || project!=HardState.PASS || consents.permitted(actor)!=1)return unknown();
        var profile=profiles.find(actor,rule.sportId());
        if(profile==null || profile.mode()==com.competitionpartner.modules.user.dto.PersonalSportPositionDtos.Mode.UNKNOWN)return unknown();
        if(profile.mode()==com.competitionpartner.modules.user.dto.PersonalSportPositionDtos.Mode.ANY)return new Assessment(HardState.PASS,rule.hardRequired());
        if(profile.mode()!=com.competitionpartner.modules.user.dto.PersonalSportPositionDtos.Mode.SELECTED)return unknown();
        var choices=profiles.matchingChoices(actor,rule.sportId());
        if(choices.isEmpty() || choices.size()>5 || choices.stream().anyMatch(p->p.id()<=0 || !p.enabled())
                || choices.stream().map(PersonalSportPositionMapper.Selection::id).distinct().count()!=choices.size())return unknown();
        return new Assessment(choices.stream().anyMatch(p->wanted.contains(p.id()))?HardState.PASS:HardState.FAIL,rule.hardRequired());
    }
    private record Assessment(HardState state,boolean hardRequired) {}
    private static Assessment unknown(){return new Assessment(HardState.UNKNOWN,false);}
}
