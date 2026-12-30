package com.competitionpartner.modules.matching.service;
import com.competitionpartner.modules.matching.mapper.CityCatalogMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Internal catalog boundary. Callers authorize their own objects before selecting city data. */
@Service
public class MatchingCityAccess {
    public record City(long id,String regionName,String cityName,boolean enabled) {}
    private final CityCatalogMapper mapper;
    public MatchingCityAccess(CityCatalogMapper mapper){this.mapper=mapper;}
    @Transactional(propagation=Propagation.MANDATORY)
    public City read(long id){return view(mapper.find(id));}
    @Transactional(propagation=Propagation.MANDATORY)
    public City lockForSelection(long id){return view(mapper.selectionLock(id));}
    private static City view(CityCatalogMapper.Row r){return r==null?null:new City(r.id,r.regionName,r.cityName,r.enabled);}
}
