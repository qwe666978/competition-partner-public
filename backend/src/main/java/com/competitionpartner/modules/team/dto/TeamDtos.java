package com.competitionpartner.modules.team.dto;

import com.competitionpartner.modules.competition.dto.StrictDraftInstantDeserializer;
import jakarta.validation.constraints.*;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class TeamDtos {
    private TeamDtos(){}
    @Schema(name="MyTeamSummary")
    public record Summary(long managedTeams,long pendingApplications,long receivedPendingInvitations) {}
    public record Create(@NotNull @Positive Long expectedCompetitionRevisionId,
        @NotBlank @Size(max=100) String name,@NotBlank @Size(max=1000) String goal,
        @NotNull @Min(1) @Max(100) Integer capacity,
        @NotNull @JsonDeserialize(using=StrictDraftInstantDeserializer.class) Instant recruitmentDeadline,
        @NotNull @AssertTrue Boolean eligibilityAcknowledged){}
    public record Dissolve(@NotNull @Positive Long expectedVersion,@NotBlank @Size(max=800) String reason){}
    @Schema(name="TeamCompletion")
    public record Complete(@NotNull @Positive Long expectedVersion,@NotBlank @Size(max=800) String reason,
        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
    @Schema(name="TeamRecruitmentClose")
    public record RecruitmentClose(@NotNull @Positive Long expectedVersion,@NotBlank @Size(max=800) String reason){}
    @Schema(name="TeamRecruitmentCloseReceipt")
    public record RecruitmentCloseReceipt(String id,long version,String recruitmentStatus){}
    public record Receipt(String id,long version,String lifecycle){}
    public record Detail(String id,String scopeId,String competitionRevisionId,String name,String goal,int capacity,
        Instant recruitmentDeadline,String reviewStatus,String lifecycle,long version,int memberCount,Instant createdAt,Instant endedAt,String endReason,String recruitmentStatus,
        @Schema(description="建队时来源，迁移不会覆盖",accessMode=Schema.AccessMode.READ_ONLY) String creationCompetitionRevisionId,String categoryCode){}
    public record Page(List<Detail> items,int page,int size,long total){}
}
