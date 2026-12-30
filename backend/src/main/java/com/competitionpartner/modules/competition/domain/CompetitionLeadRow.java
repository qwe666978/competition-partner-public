package com.competitionpartner.modules.competition.domain;

import java.time.Instant;

public class CompetitionLeadRow {
    public Long id,submitterId,assigneeId,resolvedScopeId;
    public long version;
    public String sourceUrl,sourceHost,note,status,resolutionNote;
    public Instant createdAt,claimedAt,resolvedAt;
    public boolean resolvedAvailable;
}
