package com.competitionpartner.modules.matching.domain;

import java.time.Instant;
import java.util.*;
import com.competitionpartner.modules.matching.domain.RuleMatch.Feature;

/** INTERNAL ONLY. Not an HTTP DTO. A later boundary must enforce displayable fields again. */
public record PreparedMatch(long teamId,long submissionId,long positionId,long sourceRevisionId,long teamVersion,
        long profileVersion,long consentVersion,Instant evaluatedAt,RuleMatch.Result result,
        TimeMatch.Result time,List<MemberVersion> memberVersions,Set<Feature> displayable) {
    public PreparedMatch { memberVersions=List.copyOf(memberVersions);displayable=Set.copyOf(displayable); }
    public record MemberVersion(long membershipId,long profileVersion,long consentVersion) {}
}
