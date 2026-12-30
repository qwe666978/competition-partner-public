package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.*;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import com.competitionpartner.modules.matching.dto.RecommendationDtos.*;
import com.competitionpartner.modules.matching.dto.RecommendationDtos.Part;
import com.competitionpartner.modules.matching.mapper.RecommendationPoolMapper.Row;
import java.math.BigDecimal;
import java.util.*;

/** ADR0291: collaboration hard checks remain strict; official entry eligibility is an independent unknown. */
public final class RecommendationEvaluation {
    private RecommendationEvaluation() {}
    public static final String POLICY="collaboration-v1";
    public static Result calculate(PreparedMatch prepared) {
        var original=prepared.result();var values=new EnumMap<Feature,BigDecimal>(Feature.class);
        for(var part:original.parts())values.put(part.feature(),part.value());
        var cooperationChecks=original.hardChecks().stream().filter(c->!c.code().equals("OFFICIAL_ELIGIBILITY")).toList();
        return new RuleMatchingEngine().evaluate(new Input(original.domain(),original.group()!=Group.DOMAIN_UNSUPPORTED,cooperationChecks,values));
    }
    public static Item project(Row row,PreparedMatch prepared,Result result,Long candidate) {
        boolean ranked=result.group()==Group.RANKED,known=result.group()==Group.INSUFFICIENT_PROFILE || ranked;
        var parts=result.parts().stream().map(p->new Part(p.feature().code(),p.weight(),known && p.value()!=null,ranked?p.contribution():null)).toList();
        var reasons=ranked?result.supportingReasons().stream().map(RecommendationEvaluation::reason).toList():List.<String>of();
        var missing=known?result.missing().stream().map(Feature::code).toList():List.<String>of();
        String confirmation=switch(result.group()) {
            case RANKED->"站内合作条件可计算；规则适配度不是成功概率或能力认证";
            case INSUFFICIENT_PROFILE->"可用资料或展示授权覆盖不足，不显示总分；未填写不当作已知零值";
            case NEEDS_CONFIRMATION->"合作硬条件、资料、授权或词典状态仍需确认，不显示适配分数";
            case EXCLUDED->"当前合作硬条件不满足，不进入推荐列表";
            case DOMAIN_UNSUPPORTED->"本领域暂仅支持普通招募浏览，不套用其他领域评分";
        };
        return new Item(candidate==null?null:candidate.toString(),Long.toString(row.teamId()),row.code(),row.recruitmentVersion(),row.name(),row.title(),row.categoryCode(),result.group().name(),ranked?result.displayScore():null,known?result.coverage():null,parts,reasons,missing,confirmation,"待本人及主办方确认；站内合作适配不表示具备官方参赛资格或报名成功",result.ruleVersion(),POLICY,prepared.evaluatedAt());
    }
    private static String reason(Feature feature){return switch(feature){
        case SKILL->"自述技能可补充岗位需求";
        case TIME->"共同时间或已明确的异步偏好对适配有贡献";
        case GOAL->"合作目标存在重合";
        case EXPERIENCE->"同领域自填经历与岗位期望适配，或岗位明确不限经验";
        case LOCATION->"合作方式与城市条件适配，不代表场地可达";
        case PREFERENCE->"合作偏好存在重合";
        case POSITION->"位置意愿适配，或岗位明确不限位置";
        case LEVEL->"自述水平适配，或岗位明确不限水平";
        case VENUE->"自述可达场地与团队场地要求有交集";
        case RANK->"同赛季自填段位与岗位目标接近";
        case COMMUNICATION->"双方的沟通合作偏好有交集";
    };}
}
