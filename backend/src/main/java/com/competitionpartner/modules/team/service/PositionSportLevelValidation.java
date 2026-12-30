package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionSportLevelDtos.*;
import org.springframework.http.HttpStatus;

public final class PositionSportLevelValidation {
    private PositionSportLevelValidation() {}
    public static Update normalize(Update input) {
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.mode()==null || input.hardRequired()==null)throw invalid();
        if(input.mode()!=Mode.RANGE) {
            if(input.hardRequired() || input.scaleId()!=null || input.minimumIndex()!=null || input.maximumIndex()!=null || input.targetIndex()!=null)throw invalid();
        } else {
            try {
                if(input.scaleId()==null || !input.scaleId().matches("[1-9][0-9]{0,18}") || Long.parseLong(input.scaleId())<1)throw invalid();
            } catch(NumberFormatException e) {throw invalid();}
            if(input.minimumIndex()==null || input.maximumIndex()==null || input.minimumIndex()<0 || input.maximumIndex()>19 || input.minimumIndex()>input.maximumIndex())throw invalid();
            if(input.targetIndex()!=null && (input.targetIndex()<input.minimumIndex() || input.targetIndex()>input.maximumIndex()))throw invalid();
        }
        return input;
    }
    public static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"POSITION_SPORT_LEVEL_INVALID","请核对水平模式、量表、闭区间、目标和必需标记");}
}
