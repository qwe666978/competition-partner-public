package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionSportLevelDtos.*;
import com.competitionpartner.modules.team.dto.TeamSportDtos.Sport;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.Level;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(propagation=Propagation.MANDATORY)
public class PositionSportLevelRules {
    private final PositionSportLevelMapper mapper;
    private final PositionSportMapper positions;
    private final TeamSportMapper teams;
    private final SportCatalogMapper sports;
    private final SportLevelScaleMapper scales;
    public PositionSportLevelRules(PositionSportLevelMapper mapper,PositionSportMapper positions,TeamSportMapper teams,SportCatalogMapper sports,SportLevelScaleMapper scales){
        this.mapper=mapper;this.positions=positions;this.teams=teams;this.sports=sports;this.scales=scales;
    }
    private static Rule unknown(){return new Rule(Mode.UNKNOWN,false,null,null);}
    private static Update input(PositionSportLevelMapper.Row r){return new Update(1L,r.mode(),r.hardRequired(),r.scaleId()==null?null:r.scaleId().toString(),r.minimumIndex(),r.maximumIndex(),r.targetIndex());}
    public Rule draft(long position){
        var r=mapper.rule(position);if(r==null)return unknown();
        var s=sports.find(r.sportId());if(s==null)throw new IllegalStateException("Missing referenced sport");
        Selection selection=null;
        if(r.mode()==Mode.RANGE){
            var scale=scales.find(r.sportId(),r.scaleId());var levels=scales.levels(r.scaleId());
            selection=new Selection(scale.id.toString(),scale.code,scale.name,scale.enabled,levels.get(r.minimumIndex()),levels.get(r.maximumIndex()),r.targetIndex()==null?null:levels.get(r.targetIndex()));
        }
        return new Rule(r.mode(),r.hardRequired(),new Sport(s.id.toString(),s.code,s.name,s.enabled),selection);
    }
    public long requireSelection(long team,String category,Update body){
        if(!"SPORTS".equals(category))throw new ApiException(HttpStatus.BAD_REQUEST,"POSITION_SPORT_LEVEL_DOMAIN_UNSUPPORTED","体育水平要求仅适用于体育赛事");
        Long sport=teams.selected(team);if(sport==null)throw unavailable();
        var s=sports.selectionLock(sport);if(s==null || !s.enabled)throw unavailable();
        if(body.mode()==Mode.RANGE){
            long scale=Long.parseLong(body.scaleId());
            if(mapper.lockEnabled(sport,scale)==null)throw unavailable();
            if(!completeScale(sport,scale,body.maximumIndex()))throw unavailable();
        }
        return sport;
    }
    public void requireDraft(long team,String category){
        for(var p:positions.active(team)){
            var r=mapper.rule(p.id());if(r==null)continue;
            var body=PositionSportLevelValidation.normalize(input(r));
            if(requireSelection(team,category,body)!=r.sportId())throw unavailable();
        }
    }
    public void requireProjectChange(long team,Long requested){
        if(!Objects.equals(teams.selected(team),requested) && mapper.declared(team)>0)
            throw new ApiException(HttpStatus.CONFLICT,"POSITION_SPORT_LEVEL_CLEAR_REQUIRED","请先明确清空所有未退役岗位的水平要求，再更换或清空运动项目");
    }
    public void copy(long submission){mapper.copy(submission);}
    public Available available(long team,long version,long position,String code){
        Long sport=teams.selected(team);if(sport==null)throw unavailable();
        var parent=sports.find(sport);if(parent==null || !parent.enabled)throw unavailable();
        Long id=scales.active(sport);Scale scale=null;
        if(id!=null){
            var row=scales.find(sport,id);if(!completeScale(sport,id,0))throw unavailable();
            scale=new Scale(id.toString(),row.code,row.name,java.util.List.copyOf(scales.levels(id)));
        }
        return new Available(Long.toString(team),version,Long.toString(position),code,sport.toString(),scale);
    }
    public Rule submitted(long submission,long position){
        var r=mapper.submitted(submission,position);if(r==null)return unknown();
        Selection selection=null;
        if(r.mode()==Mode.RANGE){var n=mapper.names(submission,position);
            selection=new Selection(r.scaleId().toString(),n.scaleCode(),n.scaleName(),true,
                new Level(r.minimumIndex(),n.minimumCode(),n.minimumName()),new Level(r.maximumIndex(),n.maximumCode(),n.maximumName()),
                r.targetIndex()==null?null:new Level(r.targetIndex(),n.targetCode(),n.targetName()));
        }
        return new Rule(r.mode(),r.hardRequired(),teams.submitted(submission),selection);
    }
    public boolean available(long submission,String category){
        var parent=teams.submitted(submission);
        for(long position:mapper.positions(submission)){
            var r=mapper.submitted(submission,position);
            if(parent==null || !"SPORTS".equals(category) || !parent.id().equals(Long.toString(r.sportId())))return false;
            try{
                var body=PositionSportLevelValidation.normalize(input(r));
                var s=sports.selectionLock(r.sportId());if(s==null || !s.enabled)return false;
                if(body.mode()==Mode.RANGE){
                    if(mapper.lockEnabled(r.sportId(),r.scaleId())==null)return false;
                    if(!completeScale(r.sportId(),r.scaleId(),r.maximumIndex()))return false;
                }
            }catch(ApiException e){return false;}
        }
        return true;
    }
    private boolean completeScale(long sport,long scale,int maximum){
        var row=scales.find(sport,scale);var levels=scales.levels(scale);
        if(row==null || levels.size()!=row.levelCount || levels.size()<2 || levels.size()>20 || maximum>=levels.size())return false;
        for(int i=0;i<levels.size();i++)if(levels.get(i).index()!=i)return false;
        return true;
    }
    public static ApiException unavailable(){return new ApiException(HttpStatus.CONFLICT,"POSITION_SPORT_LEVEL_UNAVAILABLE","运动项目、量表或等级当前不可用，请核对");}
}
