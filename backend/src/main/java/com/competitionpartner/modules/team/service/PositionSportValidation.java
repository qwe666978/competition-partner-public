package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionSportDtos.*;
import java.util.*;
import org.springframework.http.HttpStatus;

public final class PositionSportValidation {
    private PositionSportValidation() {}
    public static Update normalize(Update input){
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.mode()==null || input.hardRequired()==null || input.sportPositionIds()==null || input.sportPositionIds().size()>5)throw invalid();
        var ids=new TreeSet<Long>();
        for(var id:input.sportPositionIds()){
            try{if(id==null || !id.matches("[1-9][0-9]{0,18}") || !ids.add(Long.parseLong(id)))throw invalid();}
            catch(NumberFormatException e){throw invalid();}
        }
        if((input.mode()==Mode.SELECTED)!=!ids.isEmpty() || (input.mode()!=Mode.SELECTED && input.hardRequired()))throw invalid();
        return new Update(input.expectedVersion(),input.mode(),input.hardRequired(),ids.stream().map(Object::toString).toList());
    }
    public static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"POSITION_SPORT_INVALID","请核对未填写/不限位置/指定1至5项；只有指定位置可标记匹配必需");}
}
