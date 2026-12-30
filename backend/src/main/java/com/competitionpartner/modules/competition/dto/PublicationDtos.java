package com.competitionpartner.modules.competition.dto;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

public final class PublicationDtos {
    private PublicationDtos() {}
    public record PublicationAction(@NotNull @PositiveOrZero Long expectedPublicationVersion,@NotNull @Positive Long expectedRevisionId,
                                    @NotNull @PositiveOrZero Long expectedContentVersion,@NotBlank @Size(max=800) String reason) {}
    public record PublicationReceipt(String id,long publicationVersion,String publicationStatus) {}
    public record PublicationItem(String id,String title,String publicationStatus,long publicationVersion) {}
    public record PublicationPage(List<PublicationItem> items,int page,int size,long total) {}
    public record PublicationEvent(String action,String fromStatus,String toStatus,long version,String reason,Instant createdAt) {}
    public record PublicationHistoryPage(List<PublicationEvent> items,int page,int size,long total) {}
    public record PublicationDetail(String id,String title,String publicationStatus,long publicationVersion,String currentRevisionId,long contentVersion,List<PublicationEvent> events) {}
}
