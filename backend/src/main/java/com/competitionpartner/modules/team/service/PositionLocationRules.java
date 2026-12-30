package com.competitionpartner.modules.team.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionLocationDtos.*;
import com.competitionpartner.modules.team.dto.RecruitmentSubmissionDtos.Snapshot;
import com.competitionpartner.modules.team.mapper.PositionLocationMapper;
import com.competitionpartner.modules.matching.service.MatchingCityAccess;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(propagation=Propagation.MANDATORY)
public class PositionLocationRules {
    private final PositionLocationMapper mapper;private final MatchingCityAccess cities;
    public PositionLocationRules(PositionLocationMapper mapper,MatchingCityAccess cities){this.mapper=mapper;this.cities=cities;}
    public static boolean supports(String category){return category!=null && Set.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS").contains(category);}
    public Item draft(PositionLocationMapper.PositionRow p){
        var mode=mapper.mode(p.positionId());var selected=new ArrayList<City>();var unavailable=new ArrayList<String>();
        for(long id:mapper.cities(p.positionId())){var c=cities.read(id);if(c==null)throw new IllegalStateException("Missing referenced city");selected.add(new City(Long.toString(id),c.regionName(),c.cityName()));if(!c.enabled())unavailable.add(Long.toString(id));}
        return new Item(Long.toString(p.positionId()),p.code(),p.title(),new Rule(mode==null?Mode.UNKNOWN:mode,selected),List.copyOf(unavailable));
    }
    public void requireEnabled(Collection<Long> ids){if(!available(ids))throw new ApiException(HttpStatus.CONFLICT,"LOCATION_CITY_UNAVAILABLE","城市已停用或不可用，请重新选择启用项");}
    private boolean available(Collection<Long> ids){boolean okay=true;for(long id:new TreeSet<>(ids)){var c=cities.lockForSelection(id);if(c==null || !c.enabled())okay=false;}return okay;}
    public void requireDraft(long team,String category){
        var ids=new TreeSet<Long>();boolean declared=false;
        for(var p:mapper.positions(team)){var mode=mapper.mode(p.positionId());if(mode==null)continue;declared=true;var selected=mapper.cities(p.positionId());if((mode==Mode.SELECTED_CITIES)!=(selected.size()>=1 && selected.size()<=5) || mode==Mode.ANY_CITY && !selected.isEmpty())throw PositionLocationValidation.invalid();ids.addAll(selected);}
        if(declared && !supports(category))throw domain();requireEnabled(ids);
    }
    public void copy(long submission){
        mapper.copyRules(submission);
        for(long position:mapper.submittedPositions(submission)){int slot=0;for(long id:mapper.cities(position)){var c=cities.read(id);if(c==null || !c.enabled())throw new IllegalStateException("City changed inside locked transaction");mapper.frozenCity(submission,position,new City(Long.toString(id),c.regionName(),c.cityName()),++slot);}}
    }
    public Rule submitted(long submission,long position){var mode=mapper.submittedMode(submission,position);return new Rule(mode==null?Mode.UNKNOWN:mode,mapper.submittedCities(submission,position));}
    public boolean snapshotAvailable(Snapshot snapshot,String category){
        boolean declared=false;var ids=new TreeSet<Long>();
        for(var p:snapshot.positions()){var r=p.locationRequirement();if(r.mode()!=Mode.UNKNOWN)declared=true;for(var c:r.cities())ids.add(Long.parseLong(c.id()));}
        return (!declared || supports(category)) && available(ids);
    }
    public static ApiException domain(){return new ApiException(HttpStatus.BAD_REQUEST,"POSITION_LOCATION_DOMAIN_UNSUPPORTED","此地点声明仅用于学术、科技、创业和艺术类；体育电竞需使用各自领域规则");}
}
