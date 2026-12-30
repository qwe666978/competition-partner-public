package com.competitionpartner.modules.team.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

public final class TeamInvitationDtos {
    private TeamInvitationDtos() {}
    @Schema(name="TeamInvitationAccept")
    public record Accept(@NotNull @Positive Long expectedVersion,@NotNull @Positive Long expectedRecruitmentVersion,@NotBlank @Size(max=800) String reason,@NotNull @AssertTrue Boolean eligibilityAcknowledged,@NotNull @AssertTrue Boolean confirmed) {}
    @Schema(name="TeamInvitationCreate")
    public record Create(@NotNull @Positive Long targetUserId,@NotNull @Positive Long expectedRecruitmentVersion,
        @NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String positionCode,
        @NotBlank @Size(max=800) String message,@NotNull @AssertTrue Boolean eligibilityAcknowledged) {}
    @Schema(name="TeamInvitationClose")
    public record Close(@NotNull @Positive Long expectedVersion,@NotBlank @Size(max=800) String reason) {}
    @Schema(name="TeamInvitationReceipt")
    public record Receipt(String id,String teamId,long version,String state) {}
    @Schema(name="OwnTeamInvitation")
    public record Item(String id,String teamId,String scopeId,String inviterId,String targetUserId,String currentCaptainId,
        long recruitmentVersion,String positionCode,String message,String state,long version,Instant createdAt,Instant expiresAt,
        boolean deadlinePassed,boolean recruitmentAvailable,boolean originalCaptainCurrent,Instant closedAt,String closeReason) {}
    @Schema(name="OwnTeamInvitationPage")
    public record Page(List<Item> items,int page,int size,long total) {}
}
