package com.competitionpartner.modules.matching.service;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.user.mapper.*;
import com.competitionpartner.modules.team.mapper.TeamSportMapper;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import org.springframework.stereotype.Service;
@Service public class SportProjectMatchingService {
 private final SportConsentMapper consents;private final PersonalSportMapper profiles;private final TeamSportMapper teams;private final SportCatalogMapper sports;
 public SportProjectMatchingService(SportConsentMapper consents,PersonalSportMapper profiles,TeamSportMapper teams,SportCatalogMapper sports){this.consents=consents;this.profiles=profiles;this.teams=teams;this.sports=sports;}
 public HardCheck check(long actor,long submission){
  return check(actor,submission,true);
 }
 public HardCheck check(long actor,long submission,boolean allowPrivate){
  var required=teams.submitted(submission);if(required==null)return result(HardState.UNKNOWN);
  var current=sports.find(Long.parseLong(required.id()));if(current==null || !current.enabled)return result(HardState.UNKNOWN);
  if(!allowPrivate || consents.permitted(actor)!=1)return result(HardState.UNKNOWN);
  var p=profiles.find(actor);if(p==null || p.mode()==com.competitionpartner.modules.user.dto.PersonalSportDtos.Mode.UNKNOWN)return result(HardState.UNKNOWN);
  if(p.mode()==com.competitionpartner.modules.user.dto.PersonalSportDtos.Mode.NONE)return result(HardState.FAIL);
  var selected=profiles.choices(actor);if(selected.isEmpty() || selected.stream().anyMatch(s->!s.enabled()))return result(HardState.UNKNOWN);
  return result(selected.stream().anyMatch(s->s.id().equals(required.id()))?HardState.PASS:HardState.FAIL);
 }
 private static HardCheck result(HardState state){return new HardCheck("SPORT_PROJECT",state);}
}
