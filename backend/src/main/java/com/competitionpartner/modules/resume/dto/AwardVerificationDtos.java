package com.competitionpartner.modules.resume.dto;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;
public final class AwardVerificationDtos {
    private AwardVerificationDtos(){}
    public record Summary(String sourceType,String statement){}
    public record Save(@JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
        @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedContentVersion,
        List<String> awardIds,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String policyVersion,
        @JsonDeserialize(using=EvidenceReviewDtos.ConsentDeserializer.class) Boolean consentAccepted){}
    public record Selection(String awardId,boolean available){}
    public record View(long version,Long contentVersion,String state,List<Selection> selections){}
    public record Receipt(long version,long contentVersion,int selectedCount,Instant recordedAt){}
}
