package com.competitionpartner.modules.team.dto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
public final class CaptainTransferDtos {
 private CaptainTransferDtos() {}
 @Schema(name="CaptainTransferCreate") public record Create(@NotNull @Positive Long expectedTeamVersion,
  @NotNull @Positive Long targetMembershipId,@NotBlank @Size(max=800) String message) {}
 @Schema(name="CaptainTransferClose") public record Close(@NotNull @Positive Long expectedVersion,@NotBlank @Size(max=800) String reason) {}
 @Schema(name="CaptainTransferAccept") public record Accept(@NotNull @Positive Long expectedVersion,
  @NotNull @Positive Long expectedTeamVersion,@NotBlank @Size(max=800) String reason,@NotNull @AssertTrue Boolean confirmed) {}
 @Schema(name="CaptainTransferAcceptedReceipt") public record AcceptedReceipt(String id,String teamId,long version,String state,long teamVersion) {}
 @Schema(name="CaptainTransferReceipt") public record Receipt(String id,String teamId,long version,String state) {}
 @Schema(name="CaptainTransferItem") public record Item(String id,String teamId,String fromUserId,String toUserId,
  String fromMembershipId,String toMembershipId,String state,long version,String message,Instant createdAt,Instant expiresAt,
  boolean deadlinePassed,boolean contextValid,Instant closedAt,String closeReason) {}
 @Schema(name="CaptainTransferPage") public record Page(List<Item> items,int page,int size,long total) {}
}
