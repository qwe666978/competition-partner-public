package com.competitionpartner.modules.matching.service;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.mapper.MatchingLocationMapper;
import com.competitionpartner.modules.team.mapper.PositionLocationMapper;
import com.competitionpartner.modules.team.dto.PositionLocationDtos.Mode;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class LocationMatchingService {
    private final PositionLocationMapper positions;private final MatchingLocationMapper personal;private final MatchingCityAccess cities;
    public LocationMatchingService(PositionLocationMapper positions,MatchingLocationMapper personal,MatchingCityAccess cities){this.positions=positions;this.personal=personal;this.cities=cities;}
    /** Authorized caller has already checked current account, domain and public recruitment in its RR transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public HardCheck check(long actor,long submission,long position){
        return check(actor,submission,position,true);
    }
    public HardCheck check(long actor,long submission,long position,boolean allowPrivate){
        var role=positions.submittedMode(submission,position);
        if(role==null || role==Mode.UNKNOWN)return result(HardState.UNKNOWN);
        if(role==Mode.ANY_CITY)return result(HardState.PASS);
        var needed=new HashSet<>(personal.required(submission,position));
        if(needed.isEmpty() || needed.size()>5 || !enabled(needed) || !allowPrivate || !Boolean.TRUE.equals(personal.permitted(actor)))return result(HardState.UNKNOWN);
        var mode=personal.authorizedMode(actor);var accepted=mode==com.competitionpartner.modules.user.dto.PersonalLocationDtos.Mode.SELECTED_CITIES?new HashSet<>(personal.authorizedCities(actor)):Set.<Long>of();
        return result(LocationRule.evaluate(role,needed,true,mode,accepted,enabled(accepted)));
    }
    private boolean enabled(Set<Long> ids){for(long id:new TreeSet<>(ids)){var c=cities.read(id);if(c==null || !c.enabled())return false;}return true;}
    private static HardCheck result(HardState state){return new HardCheck("LOCATION",state);}
}
