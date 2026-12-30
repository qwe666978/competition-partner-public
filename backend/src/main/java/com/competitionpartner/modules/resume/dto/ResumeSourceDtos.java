package com.competitionpartner.modules.resume.dto;

import java.time.Instant;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ResumeSourceDtos {
    private ResumeSourceDtos() {}
    /** This is the entire public source projection. Never add private association IDs. */
    public record Summary(String sourceType,String competitionTitle) {}
    public record Save(
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedContentVersion,
        @JsonDeserialize(using=EvidenceReviewDtos.ConsentDeserializer.class) Boolean enabled,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String policyVersion,
        @JsonDeserialize(using=EvidenceReviewDtos.ConsentDeserializer.class) Boolean consentAccepted) {}
    public record View(long version,Long contentVersion,boolean enabled,String state,Summary source) {}
    public record Receipt(long version,long contentVersion,boolean enabled,Instant recordedAt) {}
}
