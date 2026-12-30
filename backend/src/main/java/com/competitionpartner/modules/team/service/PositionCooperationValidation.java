package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionCooperationDtos.*;
import java.util.*;
import org.springframework.http.HttpStatus;

public final class PositionCooperationValidation {
    private PositionCooperationValidation() {}
    public static Mode orUnknown(Mode mode){return mode==null?Mode.UNKNOWN:mode;}
    public static Update normalize(Update input) {
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.positions()==null || input.positions().isEmpty() || input.positions().size()>20)throw invalid();
        var seen=new HashSet<String>();var canonical=new ArrayList<PositionInput>();
        for(var p:input.positions()) {
            if(p==null || p.positionCode()==null || !p.positionCode().matches("[A-Za-z0-9_-]{1,40}") || !seen.add(p.positionCode()) || p.cooperationRequirement()==null)throw invalid();
            canonical.add(p);
        }
        canonical.sort(Comparator.comparing(PositionInput::positionCode));
        return new Update(input.expectedVersion(),List.copyOf(canonical));
    }
    public static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"POSITION_COOPERATION_INVALID","请完整提供当前岗位及五种明确合作方式之一");}
}
