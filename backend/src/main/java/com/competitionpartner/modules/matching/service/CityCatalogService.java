package com.competitionpartner.modules.matching.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.CityCatalogDtos.*;
import com.competitionpartner.modules.matching.mapper.CityCatalogMapper;
import com.competitionpartner.modules.user.service.AccountService;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class CityCatalogService {
    private final CityCatalogMapper cities;private final AccountService accounts;private final UserBlockMapper users;private final Clock clock;
    public CityCatalogService(CityCatalogMapper cities,AccountService accounts,UserBlockMapper users,Clock clock){this.cities=cities;this.accounts=accounts;this.users=users;this.clock=clock;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PublicPage list(int page,int size,String keyword){var q=query(page,size,keyword);return new PublicPage(cities.list(false,q,size,((long)page-1)*size).stream().map(r->new City(r.id.toString(),r.regionName,r.cityName)).toList(),page,size,cities.count(false,q));}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public AdminPage adminList(long actor,int page,int size,String keyword){admin(actor);var q=query(page,size,keyword);return new AdminPage(cities.list(true,q,size,((long)page-1)*size).stream().map(CityCatalogService::view).toList(),page,size,cities.count(true,q));}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public AdminCity create(long actor,Create input){
        lockAdmin(actor);var r=new CityCatalogMapper.Row();r.regionName=label(input.regionName());r.cityName=label(input.cityName());var reason=reason(input.reason());var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        try{cities.insert(r,now);}catch(DuplicateKeyException e){throw new ApiException(HttpStatus.CONFLICT,"CITY_DUPLICATE","该地区与城市组合已存在，请核对原记录，不重复建立或复用编号");}
        cities.event(r.id,1,actor,"CREATED",reason,now);r.version=1;r.enabled=false;return view(r);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public AdminCity state(long actor,long id,StateUpdate input){
        lockAdmin(actor);var r=cities.lock(id);if(r==null)throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到城市记录");
        if(input.expectedVersion()==null || input.expectedVersion()<1 || input.enabled()==null)throw invalid();
        if(r.version==Long.MAX_VALUE || r.version!=input.expectedVersion())throw new ApiException(HttpStatus.CONFLICT,"CITY_CHANGED","城市词典版本已变化，请重新读取");
        var reason=reason(input.reason());var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(cities.state(id,r.version,input.enabled(),now)!=1)throw new ApiException(HttpStatus.CONFLICT,"CITY_CHANGED","城市词典版本已变化，请重新读取");
        cities.event(id,r.version+1,actor,input.enabled()?"ENABLED":"DISABLED",reason,now);r.version++;r.enabled=input.enabled();return view(r);
    }
    private void admin(long actor){if(!accounts.me(actor).roles().contains("ADMIN"))throw new ApiException(HttpStatus.FORBIDDEN,"ACCESS_DENIED","只有管理员可以维护城市词典");}
    private void lockAdmin(long actor){if(users.lockUser(actor)==null)throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","账号不可用");admin(actor);}
    private static AdminCity view(CityCatalogMapper.Row r){return new AdminCity(r.id.toString(),r.regionName,r.cityName,r.enabled,r.version);}
    public static String label(String value){if(value==null)throw invalid();var s=value.strip();if(s.isEmpty() || s.length()>60 || s.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT))throw invalid();return s;}
    private static String reason(String value){if(value==null || value.strip().isEmpty() || value.length()>400)throw invalid();return value.strip();}
    private static String query(int page,int size,String keyword){if(page<1 || size<1 || size>50 || keyword==null || keyword.length()>60)throw invalid();return keyword.strip();}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"CITY_INVALID","请核对地区、城市、理由及分页参数");}
}
