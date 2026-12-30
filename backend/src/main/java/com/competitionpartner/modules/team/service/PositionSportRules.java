package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionSportDtos.*;
import com.competitionpartner.modules.team.dto.TeamSportDtos.Sport;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(propagation=Propagation.MANDATORY)
public class PositionSportRules {
    private final PositionSportMapper mapper;
    private final TeamSportMapper teams;
    private final SportCatalogMapper sports;
    public PositionSportRules(PositionSportMapper mapper,TeamSportMapper teams,SportCatalogMapper sports){this.mapper=mapper;this.teams=teams;this.sports=sports;}
    private static Rule unknown(){return new Rule(Mode.UNKNOWN,false,null,List.of());}
    public Rule draft(long position){
        var r=mapper.rule(position);if(r==null)return unknown();
        var s=sports.find(r.sportId());if(s==null)throw new IllegalStateException("Missing referenced sport");
        var items=mapper.ids(position).stream().map(id->mapper.item(r.sportId(),id)).toList();
        return new Rule(r.mode(),r.hardRequired(),new Sport(s.id.toString(),s.code,s.name,s.enabled),items);
    }
    public long requireSelection(long team,String category,List<Long> ids){
        if(!"SPORTS".equals(category))throw new ApiException(HttpStatus.BAD_REQUEST,"POSITION_SPORT_DOMAIN_UNSUPPORTED","运动位置条件仅适用于体育赛事");
        Long sport=teams.selected(team);if(sport==null)throw unavailable();
        var s=sports.selectionLock(sport);if(s==null || !s.enabled)throw unavailable();
        for(long id:new TreeSet<>(ids))if(mapper.lockEnabled(sport,id)==null)throw unavailable();
        return sport;
    }
    public void requireDraft(long team,String category){
        for(var p:mapper.active(team)){
            var r=mapper.rule(p.id());if(r==null)continue;
            var ids=mapper.ids(p.id());
            PositionSportValidation.normalize(new Update(1L,r.mode(),r.hardRequired(),ids.stream().map(Object::toString).toList()));
            if(requireSelection(team,category,ids)!=r.sportId())throw unavailable();
        }
    }
    public void requireProjectChange(long team,Long requested){
        if(!Objects.equals(teams.selected(team),requested) && mapper.declared(team)>0)
            throw new ApiException(HttpStatus.CONFLICT,"POSITION_SPORT_CLEAR_REQUIRED","请先明确清空所有未退役岗位的位置要求，再更换或清空运动项目");
    }
    public void copy(long submission){mapper.copyRules(submission);mapper.copyChoices(submission);}
    public Rule submitted(long submission,long position){
        var r=mapper.submittedRule(submission,position);if(r==null)return unknown();
        return new Rule(r.mode(),r.hardRequired(),teams.submitted(submission),mapper.submittedItems(submission,position));
    }
    public boolean available(long submission,String category){
        var parent=teams.submitted(submission);
        for(long position:mapper.submittedPositions(submission)){
            var r=mapper.submittedRule(submission,position);var selected=mapper.submittedItems(submission,position);
            if(parent==null || !"SPORTS".equals(category) || !parent.id().equals(Long.toString(r.sportId())))return false;
            if((r.mode()==Mode.SELECTED)!=(selected.size()>=1 && selected.size()<=5) || (r.mode()!=Mode.SELECTED && r.hardRequired()))return false;
            var sport=sports.selectionLock(r.sportId());if(sport==null || !sport.enabled)return false;
            for(long id:new TreeSet<>(selected.stream().map(s->Long.parseLong(s.id())).toList()))if(mapper.lockEnabled(r.sportId(),id)==null)return false;
        }
        return true;
    }
    public static ApiException unavailable(){return new ApiException(HttpStatus.CONFLICT,"POSITION_SPORT_UNAVAILABLE","运动项目或位置未填写、已停用或不属于当前项目，请核对");}
}
