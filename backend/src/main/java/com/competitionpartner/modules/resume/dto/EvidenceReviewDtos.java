package com.competitionpartner.modules.resume.dto;

import java.time.Instant;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;
import io.swagger.v3.oas.annotations.media.Schema;
public final class EvidenceReviewDtos {
    private EvidenceReviewDtos() {}
    @Schema(name="EvidenceReviewSubmit") public record Submit(
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String awardId,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String policyVersion,
        List<String> fileIds,
        @JsonDeserialize(using=ConsentDeserializer.class) Boolean consentAccepted) {}
    @Schema(name="EvidenceReviewWithdraw") public record Withdraw(@JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedRequestVersion) {}
    @Schema(name="OwnEvidenceReviewRequest") public record Row(String id,String experienceId,long contentVersion,String awardId,String status,long requestVersion,String policyVersion,Instant consentedAt,Instant withdrawnAt) {}
    @Schema(name="EvidenceReviewSelectedFile") public record SelectedFile(String fileId,String mediaType,long byteSize,Instant createdAt) {}
    @Schema(name="OwnEvidenceReviewDetail") public record Detail(Row request,List<SelectedFile> files,EvidenceDecisionDtos.Conclusion conclusion) {}
    @Schema(name="OwnEvidenceReviewPage") public record Page(List<Row> items,long total,int page,int size) {}
    @Schema(name="EvidenceReviewReceipt") public record Receipt(String requestId,long requestVersion,String status,Instant recordedAt) {}
    public record Command(String requestHash,String requestId,long requestVersion,String status,Instant recordedAt) {
        public Receipt receipt(){return new Receipt(requestId,requestVersion,status,recordedAt);}
    }
    public static final class ConsentDeserializer extends tools.jackson.databind.ValueDeserializer<Boolean> {
        @Override public Boolean deserialize(tools.jackson.core.JsonParser p,tools.jackson.databind.DeserializationContext c){
            if(p.currentToken()==tools.jackson.core.JsonToken.VALUE_TRUE)return true;
            if(p.currentToken()==tools.jackson.core.JsonToken.VALUE_FALSE)return false;
            return c.reportInputMismatch(Boolean.class,"Expected explicit JSON consent boolean");
        }
    }
}
