package com.competitionpartner.modules.matching.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Approved public context and authorized derived values only; never serialize PreparedMatch here. */
public final class RecommendationDtos {
    private RecommendationDtos() {}
    public record Part(String feature,BigDecimal weight,boolean known,BigDecimal contribution) {}
    public record Item(String userId,String teamId,String positionCode,long recruitmentVersion,String teamName,String positionTitle,
                       String categoryCode,String status,BigDecimal score,BigDecimal coverage,List<Part> parts,
                       List<String> reasons,List<String> missing,String confirmation,String officialEligibility,
                       String ruleVersion,String policyVersion,Instant evaluatedAt) {
        public Item{parts=List.copyOf(parts);reasons=List.copyOf(reasons);missing=List.copyOf(missing);}
    }
    public enum EmptyReason { NO_PUBLIC_POSITIONS, NO_AVAILABLE_MATCH, NO_VISIBLE_CANDIDATES }
    public record Page(List<Item> items,String nextCursor,boolean hasMore,Instant evaluatedAt,String policyVersion,
                       String notice,EmptyReason emptyReason) {
        public Page{items=List.copyOf(items);}
    }
    public record Position(String code,String title,long recruitmentVersion) {}
    public record Positions(String teamId,List<Position> items){public Positions{items=List.copyOf(items);}}
}
