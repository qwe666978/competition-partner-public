package com.competitionpartner.modules.competition.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

/** Transport types for the private draft aggregate, not the future public competition view. */
public final class CompetitionDraftDtos {
    private CompetitionDraftDtos() {}
    public record Category(String code,String name) {}
    public record Identity(
        @NotBlank @Size(max=160) String seriesName,
        @NotBlank @Size(max=160) String organizer,
        @NotBlank @Size(max=40) String editionCode,
        @NotBlank @Size(max=100) String editionName,
        @NotBlank @Size(max=40) String scopeCode,
        @Size(max=100) String scopeName) {}
    public record Content(
        @NotBlank @Size(max=160) String title,
        @NotBlank @Size(max=32) String categoryCode,
        @Size(max=4000) String summary,
        @Size(max=2000) String eligibilityText,
        @NotBlank @Size(max=16) String entryMode,
        @Min(1) @Max(100) Integer minMembers,
        @Min(1) @Max(100) Integer maxMembers,
        @NotBlank @Size(max=16) String locationMode,
        @Size(max=200) String locationText,
        @JsonDeserialize(using=StrictDraftInstantDeserializer.class) Instant registrationOpensAt,
        @JsonDeserialize(using=StrictDraftInstantDeserializer.class) Instant registrationClosesAt,
        @JsonDeserialize(using=StrictDraftInstantDeserializer.class) Instant startsAt,
        @JsonDeserialize(using=StrictDraftInstantDeserializer.class) Instant endsAt,
        @NotBlank @Size(max=64) String timeZone,
        @Size(max=2048) String announcementUrl,
        @Size(max=2048) String registrationUrl,
        @JsonDeserialize(using=StrictDraftInstantDeserializer.class) Instant sourceObservedAt,@Pattern(regexp="UNREPORTED|SUSPENDED") String registrationSuspension,@Pattern(regexp="UNREPORTED|SCHEDULED|ONGOING|ENDED|CANCELLED") String eventProgress) {}
    public record CreateRequest(@NotNull @Valid Identity identity,@NotNull @Valid Content content) {}
    public record UpdateRequest(@NotNull @PositiveOrZero Long expectedVersion,@NotNull @Valid Content content) {}
    public record IdentityResponse(String seriesId,String eventId,String seriesName,String organizer,
                                   String editionCode,String editionName,String scopeCode,String scopeName) {}
    public record Draft(String id,long version,String reviewStatus,String publicationStatus,
                        IdentityResponse identity,Content content,String announcementHost,String registrationHost,
                        Instant sourceVerifiedAt,Instant updatedAt,String revisionId,int revisionNo,String reviewNote,Instant submittedAt) {}
    public record Summary(String id,long version,String title,String seriesName,String editionName,String scopeName,
                          String categoryCode,String reviewStatus,String publicationStatus,Instant updatedAt,String revisionId,int revisionNo) {}
    @Schema(name="CompetitionDraftPage")
    public record Page(List<Summary> items,int page,int size,long total) {}
}
