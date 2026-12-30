package com.competitionpartner.modules.competition.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

public final class CompetitionLeadDtos {
    private CompetitionLeadDtos() {}
    @Schema(name="CompetitionLeadCreate")
    public record Create(@NotBlank @Size(max=2048) String sourceUrl,@NotBlank @Size(max=1000) String note) {}
    @Schema(name="CompetitionLeadDecision")
    public record Decide(@NotNull @Positive Long expectedVersion,@NotBlank @Pattern(regexp="RESOLVED|REJECTED") String outcome,
                         @Positive Long resolvedScopeId,@NotBlank @Size(max=1000) String resolutionNote) {}
    @Schema(name="CompetitionLeadReceipt")
    public record Receipt(String id,long version,String status) {}
    @Schema(name="CompetitionLeadItem")
    public record Item(String id,String sourceHost,String status,long version,Instant createdAt,boolean assignedToMe) {}
    @Schema(name="CompetitionLeadPage")
    public record Page(List<Item> items,int page,int size,long total) {}
    @Schema(name="CompetitionLeadEvent")
    public record Event(String action,long version,Instant createdAt) {}
    @Schema(name="CompetitionLeadDetail")
    public record Detail(String id,String sourceUrl,String sourceHost,String note,String status,long version,
                         String resolutionNote,String resolvedScopeId,boolean resolvedAvailable,Instant createdAt,
                         Instant claimedAt,Instant resolvedAt,List<Event> events) {}
}
