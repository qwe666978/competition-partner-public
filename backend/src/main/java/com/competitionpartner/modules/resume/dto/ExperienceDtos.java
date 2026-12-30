package com.competitionpartner.modules.resume.dto;

import java.time.*;
import java.util.List;

public final class ExperienceDtos {
    private ExperienceDtos() {}
    @io.swagger.v3.oas.annotations.media.Schema(name="PrivateExperienceCreate")
    public record Create(
                         @tools.jackson.databind.annotation.JsonDeserialize(using=TextDeserializer.class) String title,
                         @tools.jackson.databind.annotation.JsonDeserialize(using=TextDeserializer.class) String categoryCode,
                         @tools.jackson.databind.annotation.JsonDeserialize(using=TextDeserializer.class) String roleText,
                         @tools.jackson.databind.annotation.JsonDeserialize(using=TextDeserializer.class) String resultText,
                         @tools.jackson.databind.annotation.JsonDeserialize(using=StrictExperienceDateDeserializer.class) LocalDate startDate,
                         @tools.jackson.databind.annotation.JsonDeserialize(using=StrictExperienceDateDeserializer.class) LocalDate endDate) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="PrivateExperienceItem")
    public record Item(String id,long version,String visibility,String sourceType,String title,String categoryCode,
                       String roleText,String resultText,LocalDate startDate,LocalDate endDate,Instant createdAt) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="PrivateExperiencePage")
    public record Page(List<Item> items,long total,int page,int size) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="PrivateExperienceStatus")
    public record OwnerStatus(String id,long version,boolean publiclyVisible,String materialReview) {}
    public record DomainCount(String categoryCode, long amount) {}
    public record RecentAward(String experienceId, String name, String levelText, LocalDate awardedOn) {}
    public record PublicationCount(long amount, String publicId) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="PrivateExperienceOverview")
    public record Overview(List<DomainCount> domains, long awards, List<RecentAward> recentAwards,
                           PublicationCount published) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="PrivateExperienceUpdate")
    public record Update(@tools.jackson.databind.annotation.JsonDeserialize(using=VersionDeserializer.class) Long expectedVersion,Create content) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="PrivateExperienceRevision")
    public record Revision(long version,String title,String categoryCode,String roleText,String resultText,LocalDate startDate,LocalDate endDate,String sourceType,Instant recordedAt) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="PrivateExperienceHistory")
    public record History(List<Revision> items,long total,int page,int size) {}
    public static final class VersionDeserializer extends tools.jackson.databind.ValueDeserializer<Long> {
        @Override public Long deserialize(tools.jackson.core.JsonParser p,tools.jackson.databind.DeserializationContext c){
            if(p.currentToken()!=tools.jackson.core.JsonToken.VALUE_NUMBER_INT)return c.reportInputMismatch(Long.class,"Expected integer version");return p.getLongValue();
        }
    }
    public static final class TextDeserializer extends tools.jackson.databind.ValueDeserializer<String> {
        @Override public String deserialize(tools.jackson.core.JsonParser p,tools.jackson.databind.DeserializationContext c){
            if(p.currentToken()!=tools.jackson.core.JsonToken.VALUE_STRING)return c.reportInputMismatch(String.class,"Expected explicit text");
            return p.getString();
        }
    }
}
