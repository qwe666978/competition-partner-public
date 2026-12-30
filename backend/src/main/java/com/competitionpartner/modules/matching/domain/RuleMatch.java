package com.competitionpartner.modules.matching.domain;

import java.math.BigDecimal;
import java.util.*;

/** Internal value objects only. These are not API DTOs or evidence of verified eligibility. */
public final class RuleMatch {
    private RuleMatch() {}
    public enum Domain { ACADEMIC, TECHNOLOGY, ENTREPRENEURSHIP, ARTS, SPORTS, ESPORTS, OTHER }
    public enum Feature {
        SKILL("S"), TIME("T"), GOAL("G"), EXPERIENCE("E"), LOCATION("L"), PREFERENCE("P"),
        POSITION("Rpos"), LEVEL("V"), VENUE("Venu"), RANK("Rank"), COMMUNICATION("C");
        private final String code;
        Feature(String code) { this.code=code; }
        public String code() { return code; }
    }
    public enum HardState { PASS, UNKNOWN, FAIL }
    public enum Group { RANKED, INSUFFICIENT_PROFILE, NEEDS_CONFIRMATION, EXCLUDED, DOMAIN_UNSUPPORTED }
    public record HardCheck(String code, HardState state) {
        public HardCheck {
            if(code==null || !code.matches("[A-Z][A-Z0-9_]{0,63}")) throw new IllegalArgumentException("Invalid hard check code");
            Objects.requireNonNull(state,"Hard state required");
        }
    }
    public record Input(Domain domain, boolean domainSupported, List<HardCheck> hardChecks,
                        Map<Feature,BigDecimal> features) {
        public Input {
            Objects.requireNonNull(domain,"Domain required");
            hardChecks=List.copyOf(hardChecks);
            if(hardChecks.isEmpty()) throw new IllegalArgumentException("Explicit hard checks required");
            var codes=new HashSet<String>();
            for(var check:hardChecks) if(!codes.add(check.code())) throw new IllegalArgumentException("Duplicate hard check");
            var copy=new EnumMap<Feature,BigDecimal>(Feature.class);
            for(var entry:Objects.requireNonNull(features).entrySet()) {
                Objects.requireNonNull(entry.getKey(),"Feature required");
                var value=entry.getValue();
                if(value!=null && (value.signum()<0 || value.compareTo(BigDecimal.ONE)>0))
                    throw new IllegalArgumentException("Feature outside [0,1]");
                copy.put(entry.getKey(),value);
            }
            features=Collections.unmodifiableMap(copy);
        }
    }
    public record Part(Feature feature, BigDecimal weight, BigDecimal value, BigDecimal contribution) {}
    public record Result(String ruleVersion, Domain domain, Group group, BigDecimal rawScore,
                         BigDecimal displayScore, BigDecimal coverage, List<Part> parts,
                         List<Feature> missing, List<Feature> supportingReasons, List<HardCheck> hardChecks) {
        public Result {
            parts=List.copyOf(parts);missing=List.copyOf(missing);
            supportingReasons=List.copyOf(supportingReasons);hardChecks=List.copyOf(hardChecks);
        }
    }
}
