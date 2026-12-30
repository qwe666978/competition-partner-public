package com.competitionpartner.modules.competition.domain;

import java.time.Instant;

public class ArchiveAppealRow {
    public Long id;
    public long archiveVersion;
    public long scopeId,applicantId,publicationVersion;
    public String publicationStatus,archiveReason;
    public String reason,state,decisionReason;
    public Instant createdAt,decidedAt;
}
