package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.TeamSportVenueDtos.*;
import com.competitionpartner.modules.team.mapper.TeamSportVenueMapper;
import com.competitionpartner.modules.matching.service.MatchingCityAccess;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(propagation=Propagation.MANDATORY)
public class TeamSportVenueRules {
    private final TeamSportVenueMapper mapper;
    private final MatchingCityAccess cities;
    public TeamSportVenueRules(TeamSportVenueMapper mapper,MatchingCityAccess cities){this.mapper=mapper;this.cities=cities;}
    public Rule draft(long team) {
        Long id=mapper.city(team);if(id==null)return unknown();
        var city=cities.read(id);if(city==null)throw new IllegalStateException("Missing referenced city");
        return new Rule(Mode.SELECTED,new City(id.toString(),city.regionName(),city.cityName(),city.enabled()),mapper.venues(team));
    }
    public Rule submitted(long submission) {
        var city=mapper.submittedCity(submission);
        return city==null?unknown():new Rule(Mode.SELECTED,city,mapper.submittedVenues(submission));
    }
    public void requireSelection(String category,Update input) {
        if(!"SPORTS".equals(category))throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_SPORT_VENUE_DOMAIN_UNSUPPORTED","体育场地要求仅适用于体育赛事");
        if(!available(Long.parseLong(input.cityId()),input.venueIds()))throw unavailable();
    }
    public void requireDraft(long team,String category) {
        var rule=draft(team);if(rule.mode()==Mode.UNKNOWN)return;
        var input=TeamSportVenueValidation.normalize(new Update(1L,Mode.SELECTED,rule.city().id(),rule.venues().stream().map(Venue::id).toList()));
        requireSelection(category,input);
    }
    public boolean snapshotAvailable(long submission,String category) {
        var rule=submitted(submission);if(rule.mode()==Mode.UNKNOWN)return true;
        return "SPORTS".equals(category) && available(Long.parseLong(rule.city().id()),rule.venues().stream().map(Venue::id).toList());
    }
    private boolean available(long city,List<String> ids) {
        var current=cities.lockForSelection(city);
        if(current==null || !current.enabled() || ids.isEmpty() || ids.size()>5)return false;
        boolean enabled=true;
        for(long id:ids.stream().map(Long::parseLong).sorted().toList()) {
            var venue=mapper.selectionLock(city,id);if(venue==null || !venue.enabled())enabled=false;
        }
        return enabled;
    }
    public void copy(long submission,long team){mapper.copyCity(submission,team);mapper.copyVenues(submission,team);}
    private static Rule unknown(){return new Rule(Mode.UNKNOWN,null,List.of());}
    public static ApiException unavailable(){return new ApiException(HttpStatus.CONFLICT,"TEAM_SPORT_VENUE_UNAVAILABLE","城市或场地当前不可用，请核对或清空");}
}
