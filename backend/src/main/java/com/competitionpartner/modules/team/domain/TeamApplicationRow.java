package com.competitionpartner.modules.team.domain;
import java.time.Instant;
public class TeamApplicationRow {
    public String positionTitle;
    public long currentCaptainId;
    public Long acceptedMembershipId;
    public Long id;
    public long teamId,scopeId,submissionId,applicantId,recipientId,positionId,version,recruitmentVersion;
    public String message,state,positionCode,closeReason,requestType;
    public Instant createdAt,expiresAt,closedAt;
}
