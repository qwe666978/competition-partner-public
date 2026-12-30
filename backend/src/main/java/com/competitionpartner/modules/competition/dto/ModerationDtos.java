package com.competitionpartner.modules.competition.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

public final class ModerationDtos {
    private ModerationDtos() {}
    public record VersionRequest(@NotNull @PositiveOrZero Long expectedVersion) {}
    public record Checks(@NotNull @AssertTrue Boolean sourceChecked,@NotNull @AssertTrue Boolean eligibilityChecked,
                         @NotNull @AssertTrue Boolean rulesAndDatesChecked,@NotNull @AssertTrue Boolean domainsChecked,
                         @NotNull @AssertTrue Boolean duplicatesChecked) {}
    public record ApproveRequest(@NotNull @PositiveOrZero Long expectedVersion,@NotNull @Valid Checks checks) {}
    public record RejectRequest(@NotNull @PositiveOrZero Long expectedVersion,@NotBlank @Size(max=1000) String reason) {}
    public record ActionResult(String id,String revisionId,int revisionNo,long version,String reviewStatus,String publicationStatus) {}
    public record QueueItem(String revisionId,String id,int revisionNo,long version,String title,String categoryCode,
                            Instant submittedAt,boolean assignedToMe) {}
    public record QueuePage(List<QueueItem> items,int page,int size,long total) {}
    public record ReviewEvent(String action,String note,Instant createdAt) {}
    public record ReviewDetail(CompetitionDraftDtos.Draft draft,boolean assignedToMe,List<ReviewEvent> events) {}
    public record PublicIdentity(String seriesName,String organizer,String editionCode,String editionName,String scopeCode,String scopeName) {}
    public record PublicItem(String id,String revisionId,int revisionNo,String title,String categoryCode,String seriesName,
                             String organizer,String editionName,String scopeName,Instant registrationClosesAt,Instant sourceVerifiedAt,
                             Instant registrationOpensAt,String entryMode,String locationMode,String locationText,String registrationStatus,
                             String eventProgress,String teamCreationStatus) {}
    public record PublicPage(List<PublicItem> items,int page,int size,long total,Instant evaluatedAt) {}
    public record PublicDetail(String id,String revisionId,int revisionNo,PublicIdentity identity,CompetitionDraftDtos.Content content,
                               String announcementHost,String registrationHost,Instant sourceVerifiedAt,String registrationStatus,Instant evaluatedAt,
                               List<OutboundLinkDtos.Summary> links,String teamCreationStatus) {}
}
