package com.competitionpartner.modules.resume.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class EvidenceDecisionDtos {
    private EvidenceDecisionDtos() {}

    @Schema(name = "EvidenceReviewDecisionInput")
    public record Decide(
        @JsonDeserialize(using = ExperienceDtos.VersionDeserializer.class) Long expectedRequestVersion,
        @JsonDeserialize(using = ExperienceDtos.TextDeserializer.class) String decision,
        @JsonDeserialize(using = ExperienceDtos.TextDeserializer.class) String note) {}

    @Schema(name = "EvidenceReviewDecisionReceipt")
    public record Receipt(String requestId, long requestVersion, String status, Instant recordedAt) {}

    @Schema(name = "OwnEvidenceReviewConclusion")
    public record Conclusion(String decision, String note, String sourceType, Instant reviewedAt) {}

    public record Command(String requestId, String requestHash, long requestVersion, String status, Instant recordedAt) {
        public Receipt receipt() { return new Receipt(requestId, requestVersion, status, recordedAt); }
    }
}
