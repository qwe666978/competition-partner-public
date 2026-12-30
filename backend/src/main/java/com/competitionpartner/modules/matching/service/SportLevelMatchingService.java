package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.team.dto.PositionSportLevelDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.team.service.PositionSportLevelValidation;
import com.competitionpartner.modules.user.mapper.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;

/** Self-only hard checks and internal level feature; no outward score or level grant. */
@Service
public class SportLevelMatchingService {
    private final PositionSportLevelMapper requirements;
    private final TeamSportMapper teams;
    private final SportCatalogMapper sports;
    private final SportLevelScaleMapper scales;
    private final SportLevelConsentMapper consents;
    private final PersonalSportLevelMapper profiles;
    public SportLevelMatchingService(PositionSportLevelMapper requirements,TeamSportMapper teams,SportCatalogMapper sports,
            SportLevelScaleMapper scales,SportLevelConsentMapper consents,PersonalSportLevelMapper profiles){
        this.requirements=requirements;this.teams=teams;this.sports=sports;this.scales=scales;this.consents=consents;this.profiles=profiles;
    }
    public HardCheck check(long actor,long submission,long position,HardState project){
        return new HardCheck("SPORT_LEVEL",assess(actor,submission,position,project,false).state());
    }

    /** Explicit ANY needs no private level data; authorized ranges retain their full-width formula. */
    @Transactional(propagation=Propagation.MANDATORY)
    public BigDecimal feature(long actor,long submission,long position,HardState project){
        if(project!=HardState.PASS)return null;
        var assessed=assess(actor,submission,position,project,true);
        if(assessed.state()!=HardState.PASS)return null;
        if(assessed.unrestricted())return BigDecimal.ONE;
        return assessed.withinRange()
            ?MatchingFeatures.distance(BigDecimal.valueOf(assessed.level()),BigDecimal.valueOf(assessed.target()),BigDecimal.valueOf(assessed.width())):BigDecimal.ZERO;
    }

    public HardCheck recommendationCheck(long actor,long submission,long position,HardState project,boolean allowPrivate){return new HardCheck("SPORT_LEVEL",assess(actor,submission,position,project,false,allowPrivate,true).state());}
    public BigDecimal recommendationFeature(long actor,long submission,long position,HardState project,boolean allowPrivate){
        if(project!=HardState.PASS)return null;var a=assess(actor,submission,position,project,true,allowPrivate,true);if(a.state()!=HardState.PASS)return null;
        if(a.unrestricted())return BigDecimal.ONE;return a.withinRange()?MatchingFeatures.distance(BigDecimal.valueOf(a.level()),BigDecimal.valueOf(a.target()),BigDecimal.valueOf(a.width())):BigDecimal.ZERO;
    }
    private Assessment assess(long actor,long submission,long position,HardState project,boolean feature){return assess(actor,submission,position,project,feature,true,false);}
    private Assessment assess(long actor,long submission,long position,HardState project,boolean feature,boolean allowPrivate,boolean recommendation){
        var r=requirements.submitted(submission,position);
        if(r==null || r.mode()==Mode.UNKNOWN)return state(HardState.UNKNOWN);
        var parent=teams.submitted(submission);
        if(parent==null || !parent.id().equals(Long.toString(r.sportId())))return state(HardState.UNKNOWN);
        var sport=sports.find(r.sportId());if(sport==null || !sport.enabled)return state(HardState.UNKNOWN);
        if(r.mode()==Mode.ANY){
            if(r.hardRequired() || r.scaleId()!=null || r.minimumIndex()!=null || r.maximumIndex()!=null || r.targetIndex()!=null)
                return state(HardState.UNKNOWN);
            return new Assessment(HardState.PASS,null,null,0,false,true);
        }
        // Optional preferences never become hard checks or read private levels in the hard-filter phase.
        if(r.mode()!=Mode.RANGE || (!feature && !r.hardRequired() && !recommendation))return state(HardState.UNKNOWN);
        try{PositionSportLevelValidation.normalize(new Update(1L,r.mode(),r.hardRequired(),r.scaleId()==null?null:r.scaleId().toString(),r.minimumIndex(),r.maximumIndex(),r.targetIndex()));}
        catch(ApiException e){return state(HardState.UNKNOWN);}
        if(feature && r.targetIndex()==null)return state(HardState.UNKNOWN);
        var scale=scales.find(r.sportId(),r.scaleId());
        if(scale==null || !scale.enabled)return state(HardState.UNKNOWN);
        var levels=scales.levels(r.scaleId());
        if(levels.size()!=scale.levelCount || levels.size()<2 || levels.size()>20 || r.maximumIndex()>=levels.size())return state(HardState.UNKNOWN);
        for(int i=0;i<levels.size();i++)if(levels.get(i).index()!=i)return state(HardState.UNKNOWN);
        if(recommendation && !feature && !r.hardRequired())return state(HardState.PASS);
        // Authorization precedes every private profile read. Project use is independently granted.
        if(!allowPrivate || project!=HardState.PASS || consents.permitted(actor)!=1)return state(HardState.UNKNOWN);
        var profile=profiles.find(actor,r.sportId());
        if(profile==null || profile.mode()!=com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.Mode.SELECTED
                || !r.scaleId().equals(profile.scaleId()) || profile.levelIndex()==null
                || profile.levelIndex()<0 || profile.levelIndex()>=levels.size())return state(HardState.UNKNOWN);
        int level=profile.levelIndex();
        boolean withinRange=level>=r.minimumIndex() && level<=r.maximumIndex();
        if(!withinRange && r.hardRequired())return state(HardState.FAIL);
        return new Assessment(HardState.PASS,level,r.targetIndex(),levels.size()-1,withinRange,false);
    }
    private record Assessment(HardState state,Integer level,Integer target,int width,boolean withinRange,boolean unrestricted) {}
    private static Assessment state(HardState state){return new Assessment(state,null,null,0,false,false);}
}
