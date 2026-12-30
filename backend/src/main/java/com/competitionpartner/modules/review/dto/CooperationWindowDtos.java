package com.competitionpartner.modules.review.dto;

import java.time.Instant;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;

public final class CooperationWindowDtos {
    private CooperationWindowDtos() {}
    @Schema(name="CooperationWindowPrepare")
    public record Prepare(String policyVersion,
        @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed) {}
    @Schema(name="CooperationWindowReceipt")
    public record Receipt(boolean prepared,String policyVersion,Instant terminationAt,Instant opensAt,Instant closesAt) {}
    @Schema(name="CooperationWindowView")
    public record View(String state,String policyVersion,Instant terminationAt,Instant opensAt,Instant closesAt) {}
    @Schema(name="CooperationWindowPreparationCheck")
    public record PreparationCheck(String state,String policyVersion) {}
}
