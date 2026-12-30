package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import java.math.*;
import java.util.*;

/** Pure rule-v1 arithmetic. Caller must derive supported-domain and hard checks from authorized facts. */
public final class RuleMatchingEngine {
    public static final String VERSION="rule-v1";
    private static final BigDecimal THRESHOLD=new BigDecimal("0.60");
    private static final Map<Feature,BigDecimal> GENERAL=weights(
        Feature.SKILL,".35",Feature.TIME,".25",Feature.GOAL,".15",Feature.EXPERIENCE,".10",Feature.LOCATION,".10",Feature.PREFERENCE,".05");
    private static final Map<Feature,BigDecimal> SPORT=weights(
        Feature.TIME,".30",Feature.POSITION,".25",Feature.LEVEL,".20",Feature.VENUE,".15",Feature.GOAL,".10");
    private static final Map<Feature,BigDecimal> ESPORT=weights(
        Feature.TIME,".35",Feature.POSITION,".25",Feature.RANK,".20",Feature.GOAL,".15",Feature.COMMUNICATION,".05");

    public Result evaluate(Input input) {
        Objects.requireNonNull(input);
        var weights=switch(input.domain()) {
            case ACADEMIC,TECHNOLOGY,ENTREPRENEURSHIP,ARTS -> GENERAL;
            case SPORTS -> SPORT;
            case ESPORTS -> ESPORT;
            case OTHER -> Map.<Feature,BigDecimal>of();
        };
        for(var feature:input.features().keySet()) if(!weights.containsKey(feature))
            throw new IllegalArgumentException("Feature does not belong to domain strategy");
        if(!input.domainSupported() || input.domain()==Domain.OTHER)
            return result(input,Group.DOMAIN_UNSUPPORTED,null,BigDecimal.ZERO,List.of(),List.of(),List.of());
        var parts=new ArrayList<Part>();var missing=new ArrayList<Feature>();
        BigDecimal coverage=BigDecimal.ZERO,score=BigDecimal.ZERO;
        for(var entry:weights.entrySet()) {
            var feature=entry.getKey();var weight=entry.getValue();var value=input.features().get(feature);
            var contribution=value==null?BigDecimal.ZERO:weight.multiply(value).multiply(new BigDecimal("100"));
            if(value==null) missing.add(feature);else coverage=coverage.add(weight);
            score=score.add(contribution);parts.add(new Part(feature,weight,value,contribution));
        }
        Group group;
        if(input.hardChecks().stream().anyMatch(c->c.state()==HardState.FAIL)) group=Group.EXCLUDED;
        else if(input.hardChecks().stream().anyMatch(c->c.state()==HardState.UNKNOWN)) group=Group.NEEDS_CONFIRMATION;
        else group=coverage.compareTo(THRESHOLD)<0?Group.INSUFFICIENT_PROFILE:Group.RANKED;
        // Never return positive supporting reasons or a total for rejected/unknown eligibility.
        var reasons=group==Group.RANKED?parts.stream().filter(p->p.contribution().signum()>0)
            .sorted(Comparator.comparing(Part::contribution).reversed().thenComparing(p->p.feature().ordinal()))
            .limit(3).map(Part::feature).toList():List.<Feature>of();
        return result(input,group,group==Group.RANKED?score:null,coverage,parts,missing,reasons);
    }
    private static Result result(Input input,Group group,BigDecimal score,BigDecimal coverage,
                                 List<Part> parts,List<Feature> missing,List<Feature> reasons) {
        return new Result(VERSION,input.domain(),group,score,score==null?null:score.setScale(2,RoundingMode.HALF_UP),
            coverage,parts,missing,reasons,input.hardChecks());
    }
    private static Map<Feature,BigDecimal> weights(Object... pairs) {
        var map=new EnumMap<Feature,BigDecimal>(Feature.class);
        for(int i=0;i<pairs.length;i+=2) map.put((Feature)pairs[i],new BigDecimal((String)pairs[i+1]));
        return Collections.unmodifiableMap(map);
    }
}
