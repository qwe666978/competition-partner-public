package com.competitionpartner.modules.team.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionLocationDtos.*;
import java.util.*;
import org.springframework.http.HttpStatus;

public final class PositionLocationValidation {
    private PositionLocationValidation() {}
    public static Update normalize(Update input){
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.positions()==null || input.positions().isEmpty() || input.positions().size()>20)throw invalid();
        var seen=new HashSet<String>();var positions=new ArrayList<PositionInput>();
        for(var p:input.positions()){
            if(p==null || p.positionCode()==null || !p.positionCode().matches("[A-Za-z0-9_-]{1,40}") || !seen.add(p.positionCode()) || p.mode()==null || p.cityIds()==null || p.cityIds().size()>5)throw invalid();
            var ids=new TreeSet<Long>();for(var value:p.cityIds()){try{if(value==null || !value.matches("[1-9][0-9]{0,18}") || !ids.add(Long.parseLong(value)))throw invalid();}catch(NumberFormatException e){throw invalid();}}
            if((p.mode()==Mode.SELECTED_CITIES)!=!ids.isEmpty())throw invalid();
            positions.add(new PositionInput(p.positionCode(),p.mode(),ids.stream().map(Object::toString).toList()));
        }
        positions.sort(Comparator.comparing(PositionInput::positionCode));return new Update(input.expectedVersion(),List.copyOf(positions));
    }
    public static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"POSITION_LOCATION_INVALID","请完整提供当前岗位及三种地点状态；限定城市须选择1至5个不同的启用城市编号");}
}
