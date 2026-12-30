package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import java.util.Set;
import org.springframework.http.HttpStatus;

/** Literal keyword matching; neither SQL patterns nor client-provided SQL are accepted. */
public record RecruitmentSearch(String pattern,String cooperationMode,String sort,String positionPattern,Long skillId,boolean vacancyOnly,String categoryCode,boolean esportsEnabled) {
    public RecruitmentSearch withEsports(boolean enabled) { return new RecruitmentSearch(pattern,cooperationMode,sort,positionPattern,skillId,vacancyOnly,categoryCode,enabled); }
    public static RecruitmentSearch validate(String keyword,String mode,String sort) {
        return validate(keyword,mode,sort,null);
    }
    public static RecruitmentSearch validate(String keyword,String mode,String sort,String positionKeyword) {
        return validate(keyword,mode,sort,positionKeyword,null);
    }
    public static RecruitmentSearch validate(String keyword,String mode,String sort,String positionKeyword,String skill) {
        return validate(keyword,mode,sort,positionKeyword,skill,null);
    }
    public static RecruitmentSearch validate(String keyword,String mode,String sort,String positionKeyword,String skill,String vacancy) {
        return validate(keyword,mode,sort,positionKeyword,skill,vacancy,null);
    }
    public static RecruitmentSearch validate(String keyword,String mode,String sort,String positionKeyword,String skill,String vacancy,String category) {
        if(category!=null && !category.matches("[A-Z][A-Z0-9_]{0,31}"))throw invalid();
        String q=literalPattern(keyword),position=literalPattern(positionKeyword);
        if(vacancy!=null && !Set.of("true","false").contains(vacancy))throw invalid();
        Long skillId=null;
        if(skill!=null) {
            try {if(!skill.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();skillId=Long.parseLong(skill);}
            catch(NumberFormatException cause){throw invalid();}
        }
        mode=mode==null?null:mode.strip();
        if(mode!=null && !Set.of("ONLINE","OFFLINE","HYBRID").contains(mode)) throw invalid();
        sort=sort==null?"APPROVED_DESC":sort.strip();
        if(!Set.of("APPROVED_DESC","DEADLINE_ASC").contains(sort)) throw invalid();
        return new RecruitmentSearch(q,mode,sort,position,skillId,"true".equals(vacancy),category,true);
    }
    private static String literalPattern(String input) {
        if(input==null)return null;
        String value=input.strip();
        if(value.isBlank() || value.codePointCount(0,value.length())>100 || input.codePoints().anyMatch(Character::isISOControl))throw invalid();
        return "%"+value.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","团队或岗位关键词最多100字符，技能编号须为正整数，空缺筛选须为true或false，分类编码、合作方式或排序须使用支持的值");}
}
