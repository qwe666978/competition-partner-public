package com.competitionpartner.modules.team.dto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
public final class TeamApplicationDtos {
    private TeamApplicationDtos() {}
    @Schema(name="TeamApplicationSubmit")
    public record Submit(@NotNull @Positive Long expectedRecruitmentVersion,
        @NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String positionCode,
        @NotBlank @Size(max=800) String message,@NotNull @AssertTrue Boolean eligibilityAcknowledged) {}
    @Schema(name="TeamApplicationWithdraw")
    public record Withdraw(@NotNull @Positive Long expectedVersion,@NotBlank @Size(max=800) String reason) {}
    @Schema(name="TeamApplicationReject")
    public record Reject(@NotNull @Positive Long expectedVersion,@NotBlank @Size(max=800) String reason) {}
    @Schema(name="TeamApplicationApprove")
    public record Approve(@NotNull @Positive Long expectedVersion,@NotBlank @Size(max=800) String reason,
        @NotNull @AssertTrue Boolean eligibilityAcknowledged) {}
    @Schema(name="TeamApplicationReceipt") public record Receipt(String id,String teamId,long version,String state) {}
    @Schema(name="OwnTeamApplication")
    public record Item(String id,String teamId,String scopeId,long recruitmentVersion,String positionCode,String message,
        String state,long version,Instant createdAt,Instant expiresAt,boolean deadlinePassed,boolean recruitmentAvailable,
        Instant closedAt,String closeReason,boolean recruitmentCurrent) {}
    @Schema(name="OwnTeamApplicationPage") public record Page(List<Item> items,int page,int size,long total) {}
}
