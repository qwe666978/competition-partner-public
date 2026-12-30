package com.competitionpartner.modules.resume.dto;

import java.time.Instant;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PublicResumeDtos {
    private PublicResumeDtos() {}

    public record SaveProfile(
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String publicName,
        @JsonDeserialize(using=EvidenceReviewDtos.ConsentDeserializer.class) Boolean enabled,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String policyVersion,
        @JsonDeserialize(using=EvidenceReviewDtos.ConsentDeserializer.class) Boolean consentAccepted) {}

    public record Publish(
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedProfileVersion,
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedContentVersion,
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedSettingsVersion,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String policyVersion,
        @JsonDeserialize(using=EvidenceReviewDtos.ConsentDeserializer.class) Boolean consentAccepted,
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedSourceSettingsVersion,
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVerificationSettingsVersion,
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedAwardVerificationSettingsVersion) {
        public Publish(Long v,Long p,Long c,Long s,String policy,Boolean consent,Long source,Long verification) { this(v,p,c,s,policy,consent,source,verification,null); }
        public Publish(Long v,Long p,Long c,Long s,String policy,Boolean consent,Long source) { this(v,p,c,s,policy,consent,source,null); }
        public Publish(Long version,Long profile,Long content,Long settings,String policy,Boolean consent) {
            this(version,profile,content,settings,policy,consent,null);
        }
    }

    public record Withdraw(@JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion) {}
    public record Profile(String publicId, String publicName, long version, long generation,
                          boolean enabled, String state, boolean available) {}
    public record ProfileReceipt(String publicId, long version, long generation, boolean enabled, Instant recordedAt) {}
    public record Entry(long version, Long contentVersion, Long settingsVersion, boolean enabled,
                        String state, boolean publicAvailable,long sourceSettingsVersion,long verificationSettingsVersion,long awardVerificationSettingsVersion) {}
    public record EntryReceipt(long version, long contentVersion, long settingsVersion, boolean enabled, Instant recordedAt,long sourceSettingsVersion,long verificationSettingsVersion,long awardVerificationSettingsVersion) {}
    public record PublicContent(String title,String categoryCode,String sourceType,String roleText,String resultText,
            java.time.LocalDate startDate,java.time.LocalDate endDate,List<PublicAward> awards,ResumeSourceDtos.Summary source,ResumeVerificationDtos.Summary verification) {
        public static PublicContent from(PublicationSettingsDtos.Content c,ResumeSourceDtos.Summary source,ResumeVerificationDtos.Summary verification,List<PublicAward> awards) {
            return new PublicContent(c.title(),c.categoryCode(),c.sourceType(),c.roleText(),c.resultText(),c.startDate(),c.endDate(),awards,source,verification);
        }
    }
    public record PublicAward(String name,String levelText,java.time.LocalDate awardedOn,String sourceType,AwardVerificationDtos.Summary verification) {}
    public record Page(String publicId, String publicName, List<PublicContent> items,
                       long total,int page,int size,
                       @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                       com.competitionpartner.modules.review.dto.ReviewSummaryDtos.Summary reviewSummary) {}
}
