package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionTimeDtos.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.http.HttpStatus;

public final class PositionTimeValidation {
    private static final BigDecimal STEP=new BigDecimal("0.25"),MAX=new BigDecimal("168");
    private PositionTimeValidation() {}
    public static Rule unknown(){return new Rule(SyncMode.UNKNOWN,null,false);}
    public static Rule orUnknown(Rule rule){return rule==null?unknown():rule;}
    public static Rule normalize(Rule rule) {
        if(rule==null || rule.syncMode()==null || rule.hardMinimum()==null)throw invalid();
        var hours=rule.weeklyHours();
        if(rule.syncMode()!=SyncMode.REQUIRED) {
            if(hours!=null || rule.hardMinimum())throw invalid();
        } else {
            if(hours!=null && (hours.scale()>2 || hours.compareTo(STEP)<0 || hours.compareTo(MAX)>0 || hours.remainder(STEP).signum()!=0))throw invalid();
            if(rule.hardMinimum() && hours==null)throw invalid();
        }
        return new Rule(rule.syncMode(),hours==null?null:hours.setScale(2),rule.hardMinimum());
    }
    public static Update normalize(Update input) {
        if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.positions()==null || input.positions().isEmpty() || input.positions().size()>20)throw invalid();
        var seen=new HashSet<String>();var canonical=new ArrayList<PositionInput>();
        for(var position:input.positions()) {
            if(position==null || position.positionCode()==null || !position.positionCode().matches("[A-Za-z0-9_-]{1,40}") || !seen.add(position.positionCode()))throw invalid();
            canonical.add(new PositionInput(position.positionCode(),normalize(position.timeRequirement())));
        }
        canonical.sort(Comparator.comparing(PositionInput::positionCode));
        return new Update(input.expectedVersion(),List.copyOf(canonical));
    }
    public static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"POSITION_TIME_INVALID","请完整提供当前岗位及明确同步状态；共同小时为0.25～168且以0.25递增，硬下限须填写小时，未知或不要求同步不能附带小时/硬下限");}
}
