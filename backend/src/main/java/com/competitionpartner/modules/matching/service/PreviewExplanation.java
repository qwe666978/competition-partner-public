package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import java.util.List;

/** Self-only, fixed vocabulary. Never render internal codes, feature values or member data. */
public final class PreviewExplanation {
    private PreviewExplanation() {}
    private record Wording(String code,String failed,String unknown) {}
    private static final List<Wording> WORDS=List.of(
        new Wording("ESPORT_GAME","电竞游戏条件不满足","游戏意愿资料、授权、团队声明或词典状态尚无法核对"),
        new Wording("ESPORT_REGION","电竞区服条件不满足","区服意愿资料、授权、团队声明或词典状态尚无法核对"),
        new Wording("ESPORT_PLATFORM","电竞平台条件不满足","游戏平台意愿资料、授权、团队声明或词典状态尚无法核对"),
        new Wording("ESPORT_ROLE","电竞位置条件不满足","电竞位置意愿、授权或要求待确认"),
        new Wording("ESPORT_RANK","电竞段位不在允许区间","赛季、段位资料或授权待确认"),
        new Wording("ESPORT_TIME","训练时间未达到硬下限","训练时间或授权待确认"),
        new Wording("SPORT_PROJECT","运动项目条件不满足","运动项目资料、授权、团队声明或词典状态尚无法核对"),
        new Wording("SPORT_POSITION","运动位置条件不满足","运动位置资料、授权、岗位声明或词典状态尚无法核对"),
        new Wording("SPORT_LEVEL","运动水平条件不满足","运动水平资料、授权、岗位区间或量表版本尚无法核对"),
        new Wording("SPORT_VENUE","体育场地条件不满足","体育场地资料、授权、已审声明或词典状态尚无法核对"),
        new Wording("SPORT_TIME","体育共同时间未达到岗位硬下限","体育时间资料、授权或已审时间声明尚无法核对"),
        new Wording("SPORTS_OTHER_CONDITIONS","其他体育条件不满足","其他体育合作条件需进一步确认"),
        new Wording("HARD_SKILLS","岗位硬技能条件不满足","岗位硬技能资料或授权不足，暂无法核对"),
        new Wording("COMMON_TIME_MINIMUM","共同时间未达到岗位硬下限","共同时间硬下限尚无法核对"),
        new Wording("COOPERATION_MODE","合作方式条件不满足","合作方式资料、授权或岗位声明尚无法核对"),
        new Wording("LOCATION","地点条件不满足","地点资料、授权、岗位声明或词典状态尚无法核对"));
    public static String explain(Group group,List<HardCheck> checks){
        if(group==Group.DOMAIN_UNSUPPORTED)return "该领域的匹配条件尚未实现，请使用普通招募浏览。";
        var failed=new java.util.ArrayList<String>();var unknown=new java.util.ArrayList<String>();
        for(var word:WORDS){
            var state=checks.stream().filter(c->c.code().equals(word.code())).map(HardCheck::state).findFirst().orElse(null);
            if(state==HardState.FAIL)failed.add(word.failed());
            else if(state==HardState.UNKNOWN)unknown.add(word.unknown());
        }
        var message=new StringBuilder(group==Group.EXCLUDED?"当前资料不满足部分可判断条件；这不是官方资格结论。":"部分资格或合作条件仍需确认；暂不提供匹配总分或入队保证。");
        if(!failed.isEmpty())message.append("不满足：").append(String.join("；",failed)).append("。");
        if(!unknown.isEmpty())message.append("待确认：").append(String.join("；",unknown)).append("。");
        message.append("参赛资格仍需本人及官方确认。以上仅供本人核对，不代表其他条件已满足。");
        return message.toString();
    }
}
