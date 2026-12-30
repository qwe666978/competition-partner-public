package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.TeamSportVenueDtos.*;
import java.util.*;
import org.springframework.http.HttpStatus;

public final class TeamSportVenueValidation {
    private TeamSportVenueValidation() {}
    public static Update normalize(Update input) {
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.mode()==null || input.venueIds()==null)throw invalid();
        if(input.mode()==Mode.UNKNOWN) {
            if(input.cityId()!=null || !input.venueIds().isEmpty())throw invalid();
            return new Update(input.expectedVersion(),Mode.UNKNOWN,null,List.of());
        }
        id(input.cityId());
        if(input.venueIds().isEmpty() || input.venueIds().size()>5)throw invalid();
        var selected=new TreeSet<Long>();
        for(String value:input.venueIds())if(!selected.add(id(value)))throw invalid();
        return new Update(input.expectedVersion(),Mode.SELECTED,input.cityId(),selected.stream().map(Object::toString).toList());
    }
    private static long id(String value) {
        try { if(value==null || !value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException(); return Long.parseLong(value); }
        catch(NumberFormatException e){throw invalid();}
    }
    public static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"TEAM_SPORT_VENUE_INVALID","请选择未填写，或一个城市及1至5个不同场地");}
}
