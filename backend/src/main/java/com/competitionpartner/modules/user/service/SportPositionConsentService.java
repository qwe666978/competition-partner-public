package com.competitionpartner.modules.user.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.SportPositionConsentDtos.*;
import com.competitionpartner.modules.user.mapper.*;
import java.time.Clock;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service public class SportPositionConsentService {
 private final SportPositionConsentMapper consents;private final UserBlockMapper users;private final AccountService accounts;private final Clock clock;
 public SportPositionConsentService(SportPositionConsentMapper consents,UserBlockMapper users,AccountService accounts,Clock clock){this.consents=consents;this.users=users;this.accounts=accounts;this.clock=clock;}
 @Transactional(readOnly=true) public Consent read(long actor){accounts.me(actor);var r=consents.find(actor);return r==null?new Consent(0,false):r;}
 @Transactional(isolation=Isolation.READ_COMMITTED) public Consent save(long actor,Update input){
  var account=users.lockUser(actor);if(account==null)throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","账号不可用");accounts.me(actor);
  if(input==null || input.expectedVersion()==null || input.expectedVersion()<0 || input.useForMatching()==null)throw new ApiException(HttpStatus.BAD_REQUEST,"SPORT_POSITION_CONSENT_INVALID","请核对运动位置使用授权");
  if(input.useForMatching() && !"ADULT".equals(account.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","仅有效成年账号可开启授权");
  var old=consents.find(actor);long version=old==null?0:old.version();
  if(version==Long.MAX_VALUE || version!=input.expectedVersion())throw new ApiException(HttpStatus.CONFLICT,"SPORT_POSITION_CONSENT_CHANGED","运动位置授权已变化，请重新读取");
  if(old==null)consents.insert(actor,input.useForMatching(),clock.instant());else if(consents.update(actor,version,input.useForMatching(),clock.instant())!=1)throw new ApiException(HttpStatus.CONFLICT,"SPORT_POSITION_CONSENT_CHANGED","运动位置授权已变化，请重新读取");
  return new Consent(version+1,input.useForMatching());
 }
}
