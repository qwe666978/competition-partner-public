package com.competitionpartner.modules.user.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.PersonalSportDtos.*;
import com.competitionpartner.modules.user.mapper.*;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class PersonalSportService {
 private final AccountService accounts;private final UserBlockMapper users;private final PersonalSportMapper preferences;private final SportCatalogMapper sports;private final Clock clock;
 public PersonalSportService(AccountService accounts,UserBlockMapper users,PersonalSportMapper preferences,SportCatalogMapper sports,Clock clock){this.accounts=accounts;this.users=users;this.preferences=preferences;this.sports=sports;this.clock=clock;}
 @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
 public Preference read(long actor){accounts.me(actor);return view(actor);}
 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Preference save(long actor,Update input){
  if(users.lockUser(actor)==null)throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","账号不可用");accounts.me(actor);
  if(input==null || input.expectedVersion()==null || input.expectedVersion()<0 || input.mode()==null || input.sportIds()==null || input.sportIds().size()>5)throw invalid();
  var ids=new TreeSet<Long>();
  for(var id:input.sportIds()){try{if(id==null || !id.matches("[1-9][0-9]{0,18}") || !ids.add(Long.parseLong(id)))throw invalid();}catch(NumberFormatException e){throw invalid();}}
  if(input.mode()==Mode.SELECTED?ids.isEmpty():!ids.isEmpty())throw invalid();
  var current=preferences.find(actor);long version=current==null?0:current.version();
  if(version==Long.MAX_VALUE || version!=input.expectedVersion())throw new ApiException(HttpStatus.CONFLICT,"SPORT_PREFERENCE_CHANGED","运动意愿已变化，请重新读取核对");
  for(long id:ids){var sport=sports.selectionLock(id);if(sport==null || !sport.enabled)throw new ApiException(HttpStatus.CONFLICT,"SPORT_UNAVAILABLE","所选运动项目已不可用，请重新选择或清空意愿");}
  var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
  if(current==null)preferences.insert(actor,input.mode(),now);else if(preferences.update(actor,version,input.mode(),now)!=1)throw new ApiException(HttpStatus.CONFLICT,"SPORT_PREFERENCE_CHANGED","运动意愿已变化，请重新读取核对");
  preferences.clear(actor);for(long id:ids)preferences.add(actor,id);return view(actor);
 }
 private Preference view(long actor){var row=preferences.find(actor);return row==null?new Preference(0,Mode.UNKNOWN,List.of()):new Preference(row.version(),row.mode(),preferences.choices(actor));}
 private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"SPORT_PREFERENCE_INVALID","请选择未填写、暂无意愿或1至5个不重复的运动项目");}
}
