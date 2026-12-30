package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.Group;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

/** Deterministic ordering only. Eligibility and authorized score projection happen before this class. */
public final class RecommendationOrdering {
    private RecommendationOrdering() {}
    public enum Sort { SCORE_DESC, APPROVED_DESC, DEADLINE_ASC }
    public record Key(Group group,BigDecimal score,Instant verifiedAt,Instant publishedAt,
                      Instant deadline,long subjectId,long positionId) {
        public Key {
            Objects.requireNonNull(group);
            if(group==Group.RANKED && (score==null || score.signum()<0 || score.compareTo(new BigDecimal("100"))>0))
                throw new IllegalArgumentException("Ranked results need a real score in [0,100]");
            if(group!=Group.RANKED && score!=null)
                throw new IllegalArgumentException("Unknown, excluded and insufficient results cannot have scores");
            if(subjectId<=0 || positionId<=0)throw new IllegalArgumentException("Stable positive identifiers required");
        }
    }
    public static Comparator<Key> comparator(Sort sort) {
        Objects.requireNonNull(sort);
        Comparator<Instant> recent=Comparator.nullsLast(Comparator.reverseOrder());
        Comparator<Key> order=Comparator.comparingInt(k->groupOrder(k.group()));
        if(sort==Sort.SCORE_DESC) order=order.thenComparing(Key::score,Comparator.nullsLast(Comparator.reverseOrder()));
        if(sort==Sort.DEADLINE_ASC) order=order.thenComparing(Key::deadline,Comparator.nullsLast(Comparator.naturalOrder()));
        if(sort==Sort.APPROVED_DESC) order=order.thenComparing(Key::publishedAt,recent);
        return order.thenComparing(Key::verifiedAt,recent).thenComparing(Key::publishedAt,recent)
            .thenComparingLong(Key::subjectId).thenComparingLong(Key::positionId);
    }
    private static int groupOrder(Group group) {
        return switch(group) {
            case RANKED->0;
            case INSUFFICIENT_PROFILE->1;
            case NEEDS_CONFIRMATION->2;
            case DOMAIN_UNSUPPORTED->3;
            case EXCLUDED->4;
        };
    }
}
