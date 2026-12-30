package com.competitionpartner.modules.matching.service;

import java.math.*;
import java.util.*;

/** Feature arithmetic over explicit, already-authorized values; absent data is never inferred. */
public final class MatchingFeatures {
    private MatchingFeatures() {}
    private static final MathContext PRECISION=MathContext.DECIMAL128;
    public record SkillNeed(String id,int required,int importance) {
        public SkillNeed {
            if(id==null || id.isBlank() || required<1 || required>5 || importance<1 || importance>10)
                throw new IllegalArgumentException("Invalid skill requirement");
        }
    }
    public static BigDecimal skillGain(List<SkillNeed> needs,Map<String,Integer> teamCoverage,Map<String,Integer> candidate) {
        Objects.requireNonNull(needs);Objects.requireNonNull(teamCoverage);Objects.requireNonNull(candidate);
        var ids=new HashSet<String>();
        for(var need:needs) if(!ids.add(need.id())) throw new IllegalArgumentException("Duplicate skill requirement");
        validateLevels(teamCoverage);validateLevels(candidate);
        if(needs.isEmpty()) return null;
        // 0 is explicitly known no coverage; a missing key is unknown, including member consent gaps.
        for(var need:needs) if(teamCoverage.get(need.id())==null || candidate.get(need.id())==null) return null;
        BigDecimal gain=BigDecimal.ZERO,gap=BigDecimal.ZERO,attainment=BigDecimal.ZERO,total=BigDecimal.ZERO;
        for(var need:needs) {
            int c=teamCoverage.get(need.id()),u=candidate.get(need.id()),r=need.required(),a=need.importance();
            gap=gap.add(BigDecimal.valueOf((long)a*Math.max(0,r-c)));
            gain=gain.add(BigDecimal.valueOf((long)a*Math.max(0,Math.min(r,Math.max(c,u))-c)));
            attainment=attainment.add(BigDecimal.valueOf(a).multiply(BigDecimal.valueOf(Math.min(u,r)).divide(BigDecimal.valueOf(r),PRECISION)));
            total=total.add(BigDecimal.valueOf(a));
        }
        return gap.signum()==0?attainment.divide(total,PRECISION):gain.divide(gap,PRECISION);
    }
    public static BigDecimal jaccard(Set<String> left,Set<String> right) {
        validateTags(left);validateTags(right);
        if(left==null || right==null || left.isEmpty() || right.isEmpty()) return null;
        var union=new HashSet<>(left);union.addAll(right);var intersection=new HashSet<>(left);intersection.retainAll(right);
        return BigDecimal.valueOf(intersection.size()).divide(BigDecimal.valueOf(union.size()),PRECISION);
    }
    public static BigDecimal venueCoverage(Set<String> reachable,Set<String> required) {
        validateTags(reachable);validateTags(required);
        if(reachable==null || required==null || reachable.isEmpty() || required.isEmpty()) return null;
        var intersection=new HashSet<>(reachable);intersection.retainAll(required);
        return BigDecimal.valueOf(intersection.size()).divide(BigDecimal.valueOf(required.size()),PRECISION);
    }
    public static BigDecimal experience(Integer count,Integer expected,boolean explicitlyUnlimited) {
        if(count!=null && count<0 || expected!=null && expected<1) throw new IllegalArgumentException("Invalid experience count");
        if(explicitlyUnlimited) {
            if(expected!=null) throw new IllegalArgumentException("Conflicting experience requirement");
            return BigDecimal.ONE;
        }
        if(count==null || expected==null) return null;
        return BigDecimal.valueOf(count).divide(BigDecimal.valueOf(expected),PRECISION).min(BigDecimal.ONE);
    }
    public static BigDecimal timeRatio(BigDecimal overlapHours,BigDecimal requiredHours) {
        if(overlapHours!=null && overlapHours.signum()<0 || requiredHours!=null && requiredHours.signum()<=0)
            throw new IllegalArgumentException("Invalid time amount");
        return overlapHours==null || requiredHours==null?null:overlapHours.divide(requiredHours,PRECISION).min(BigDecimal.ONE);
    }
    public static BigDecimal distance(BigDecimal value,BigDecimal target,BigDecimal width) {
        if(width!=null && width.signum()<=0) throw new IllegalArgumentException("Scale width must be positive");
        if(value==null || target==null || width==null) return null;
        return BigDecimal.ONE.subtract(value.subtract(target).abs().divide(width,PRECISION)).max(BigDecimal.ZERO);
    }
    private static void validateLevels(Map<String,Integer> levels) {
        for(var entry:levels.entrySet()) {
            if(entry.getKey()==null || entry.getKey().isBlank() || entry.getValue()!=null && (entry.getValue()<0 || entry.getValue()>5))
                throw new IllegalArgumentException("Invalid known skill level");
        }
    }
    private static void validateTags(Set<String> tags) {
        if(tags!=null && tags.stream().anyMatch(s->s==null || s.isBlank())) throw new IllegalArgumentException("Invalid tag");
    }
}
