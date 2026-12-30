package com.competitionpartner.modules.matching.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.SportCatalogDtos.*;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import com.competitionpartner.modules.user.service.AccountService;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class SportCatalogService {
    private final SportCatalogMapper sports;private final AccountService accounts;private final UserBlockMapper users;private final Clock clock;
    public SportCatalogService(SportCatalogMapper sports,AccountService accounts,UserBlockMapper users,Clock clock){this.sports=sports;this.accounts=accounts;this.users=users;this.clock=clock;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public PublicPage list(int page,int size,String keyword){var q=query(page,size,keyword);return new PublicPage(sports.list(false,q,size,((long)page-1)*size).stream().map(r->new Sport(r.id.toString(),r.code,r.name)).toList(),page,size,sports.count(false,q));}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public AdminPage adminList(long actor,int page,int size,String keyword){admin(actor);var q=query(page,size,keyword);return new AdminPage(sports.list(true,q,size,((long)page-1)*size).stream().map(SportCatalogService::view).toList(),page,size,sports.count(true,q));}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public AdminSport create(long actor,Create input){
        lockAdmin(actor);var r=new SportCatalogMapper.Row();r.code=code(input.code());r.name=label(input.name());var reason=reason(input.reason());var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        try{sports.insert(r,now);}catch(DuplicateKeyException e){throw new ApiException(HttpStatus.CONFLICT,"SPORT_DUPLICATE","该运动项目编码已存在，请核对原记录，不重复建立或复用编号");}
        sports.event(r.id,1,actor,"CREATED",reason,now);r.version=1;r.enabled=false;return view(r);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public AdminSport state(long actor,long id,StateUpdate input){
        lockAdmin(actor);var r=sports.lock(id);if(r==null)throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到运动项目记录");
        if(input.expectedVersion()==null || input.expectedVersion()<1 || input.enabled()==null)throw invalid();
        if(r.version==Long.MAX_VALUE || r.version!=input.expectedVersion())throw new ApiException(HttpStatus.CONFLICT,"SPORT_CHANGED","运动项目词典版本已变化，请重新读取");
        var reason=reason(input.reason());var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(sports.state(id,r.version,input.enabled(),now)!=1)throw new ApiException(HttpStatus.CONFLICT,"SPORT_CHANGED","运动项目词典版本已变化，请重新读取");
        sports.event(id,r.version+1,actor,input.enabled()?"ENABLED":"DISABLED",reason,now);r.version++;r.enabled=input.enabled();return view(r);
    }
    private void admin(long actor){if(!accounts.me(actor).roles().contains("ADMIN"))throw new ApiException(HttpStatus.FORBIDDEN,"ACCESS_DENIED","只有管理员可以维护运动项目词典");}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public AdminSport rename(long actor,long id,NameUpdate input){
        lockAdmin(actor);var row=sports.lock(id);
        if(row==null)throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到运动项目记录");
        if(input.expectedVersion()==null || input.expectedVersion()<1)throw invalid();
        if(row.version==Long.MAX_VALUE || row.version!=input.expectedVersion())throw new ApiException(HttpStatus.CONFLICT,"SPORT_CHANGED","运动项目版本已变化，请重新读取");
        var name=label(input.name());var why=reason(input.reason());var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        if(sports.rename(id,row.version,name,now)!=1)throw new ApiException(HttpStatus.CONFLICT,"SPORT_CHANGED","运动项目版本已变化，请重新读取");
        sports.event(id,row.version+1,actor,"RENAMED",why,now);row.name=name;row.version++;return view(row);
    }
    public static String code(String value){if(value==null || !value.matches("[A-Z][A-Z0-9_]{1,39}"))throw invalid();return value;}
    private void lockAdmin(long actor){if(users.lockUser(actor)==null)throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","账号不可用");admin(actor);}
    private static AdminSport view(SportCatalogMapper.Row r){return new AdminSport(r.id.toString(),r.code,r.name,r.enabled,r.version);}
    public static String label(String value){if(value==null)throw invalid();var s=value.strip();if(s.isEmpty() || s.length()>60 || s.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT))throw invalid();return s;}
    private static String reason(String value){if(value==null || value.strip().isEmpty() || value.length()>400)throw invalid();return value.strip();}
    private static String query(int page,int size,String keyword){if(page<1 || size<1 || size>50 || keyword==null || keyword.length()>60)throw invalid();return keyword.strip();}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"SPORT_INVALID","请核对编码、运动项目、理由及分页参数");}
}
