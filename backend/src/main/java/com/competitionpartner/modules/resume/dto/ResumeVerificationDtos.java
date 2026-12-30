package com.competitionpartner.modules.resume.dto;

import java.time.Instant;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ResumeVerificationDtos {
    private ResumeVerificationDtos() {}
    /** This is the entire public verification projection. Never add review IDs or notes. */
    public record Summary(String sourceType,String statement) {}
    public record Save(
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedContentVersion,
        @JsonDeserialize(using=EvidenceReviewDtos.ConsentDeserializer.class) Boolean enabled,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String policyVersion,
        @JsonDeserialize(using=EvidenceReviewDtos.ConsentDeserializer.class) Boolean consentAccepted) {}
    public record View(long version,Long contentVersion,boolean enabled,String state,Summary verification) {}
    public record Receipt(long version,long contentVersion,boolean enabled,Instant recordedAt) {}
}
