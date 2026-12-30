package com.competitionpartner.modules.team.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionExperienceDtos.*;
import java.util.*;
import org.springframework.http.HttpStatus;
public final class PositionExperienceValidation {
 private PositionExperienceValidation() {}
 public static Rule orUnknown(Rule rule){return rule==null?new Rule(Mode.UNKNOWN,null):rule;}
 public static Update normalize(Update input){
  if(input==null || input.expectedVersion()==null || input.expectedVersion()<1 || input.positions()==null || input.positions().isEmpty() || input.positions().size()>20)throw invalid();
  var seen=new HashSet<String>();var rows=new ArrayList<PositionInput>();for(var p:input.positions()){
   if(p==null || p.positionCode()==null || !p.positionCode().matches("[A-Za-z0-9_-]{1,40}") || !seen.add(p.positionCode()))throw invalid();var r=p.experienceRequirement();
   if(r==null || r.mode()==null || (r.mode()==Mode.EXPECTED ? r.expectedCount()==null || r.expectedCount()<1 || r.expectedCount()>20 : r.expectedCount()!=null))throw invalid();rows.add(p);
  }rows.sort(Comparator.comparing(PositionInput::positionCode));return new Update(input.expectedVersion(),List.copyOf(rows));
 }
 public static boolean supports(String code){return code!=null && Set.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS").contains(code);}
 public static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"POSITION_EXPERIENCE_INVALID","请完整提供岗位经验三态；期望次数须为1至20整数，未填写或不限时次数须为空");}
}
