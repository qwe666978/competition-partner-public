package com.competitionpartner.modules.team.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.TeamSportDtos.*;
import com.competitionpartner.modules.team.mapper.TeamSportMapper;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
@Service public class TeamSportRules {
 private final TeamSportMapper mapper;private final SportCatalogMapper sports;private final PositionSportRules positions;private final PositionSportLevelRules levels;private final TeamSportVenueRules venues;
 public TeamSportRules(TeamSportMapper mapper,SportCatalogMapper sports,PositionSportRules positions,PositionSportLevelRules levels,TeamSportVenueRules venues){this.mapper=mapper;this.sports=sports;this.positions=positions;this.levels=levels;this.venues=venues;}
 public Rule draft(long team){var s=mapper.draft(team);return new Rule(s==null?Mode.UNKNOWN:Mode.SELECTED,s);}
 public Rule submitted(long id){var s=mapper.submitted(id);return new Rule(s==null?Mode.UNKNOWN:Mode.SELECTED,s);}
 public void requireDraft(long team,String category){var id=mapper.selected(team);if(id!=null)require(id,category);positions.requireDraft(team,category);levels.requireDraft(team,category);venues.requireDraft(team,category);}
 public void require(long id,String category){if(!"SPORTS".equals(category))throw new ApiException(HttpStatus.BAD_REQUEST,"TEAM_SPORT_DOMAIN_UNSUPPORTED","运动项目声明仅适用于体育赛事");var s=sports.selectionLock(id);if(s==null || !s.enabled)throw new ApiException(HttpStatus.CONFLICT,"TEAM_SPORT_UNAVAILABLE","运动项目已停用或不存在，请核对");}
 public boolean available(long submission,String category){var s=mapper.submitted(submission);if(s==null)return true;if(!"SPORTS".equals(category))return false;var current=sports.selectionLock(Long.parseLong(s.id()));return current!=null && current.enabled;}
 public boolean positionsAvailable(long submission,String category){return positions.available(submission,category);}
 public boolean levelsAvailable(long submission,String category){return levels.available(submission,category);}
 public boolean venuesAvailable(long submission,String category){return venues.snapshotAvailable(submission,category);}
 public com.competitionpartner.modules.team.dto.TeamSportVenueDtos.Rule submittedVenues(long submission){return venues.submitted(submission);}
 public void copyVenues(long submission,long team){venues.copy(submission,team);}
 public com.competitionpartner.modules.team.dto.PositionSportLevelDtos.Rule submittedLevel(long submission,long position){return levels.submitted(submission,position);}
 public void requireProjectChange(long team,Long requested){positions.requireProjectChange(team,requested);levels.requireProjectChange(team,requested);}
 public void copyPositions(long submission){positions.copy(submission);levels.copy(submission);}
 public com.competitionpartner.modules.team.dto.PositionSportDtos.Rule submittedPosition(long submission,long position){return positions.submitted(submission,position);}
}
