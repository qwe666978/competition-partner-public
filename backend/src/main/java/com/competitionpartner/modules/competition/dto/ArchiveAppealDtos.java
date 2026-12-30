package com.competitionpartner.modules.competition.dto;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

public final class ArchiveAppealDtos {
    private ArchiveAppealDtos() {}
    public record ArchiveAppealRequest(@NotNull @Positive Long archiveVersion,@NotBlank @Size(max=2000) String reason) {}
    public record ArchiveAppealReceipt(String id,long archiveVersion,String state) {}
    public record ArchiveAppealItem(String id,long archiveVersion,String reason,String state,Instant createdAt,String decisionReason,Instant decidedAt) {}
    public record ArchiveAppealPage(List<ArchiveAppealItem> items,int page,int size,long total,String publicationStatus,long publicationVersion,boolean canSubmit) {}
    public record AppealReviewItem(String id,String scopeId,long archiveVersion,Instant createdAt,boolean archiveCurrent) {}
    public record AppealReviewPage(List<AppealReviewItem> items,int page,int size,long total) {}
    public record AppealReviewDetail(ArchiveAppealItem appeal,String scopeId,String archiveReason,String publicationStatus,long publicationVersion,boolean archiveCurrent) {}
    public record AppealDecisionRequest(@NotNull @Positive Long expectedArchiveVersion,@NotNull @PositiveOrZero Long expectedPublicationVersion,@NotBlank String decision,@NotBlank @Size(max=800) String reason) {}
    public record AppealDecisionReceipt(String id,String state,String publicationStatus,long publicationVersion) {}
}
