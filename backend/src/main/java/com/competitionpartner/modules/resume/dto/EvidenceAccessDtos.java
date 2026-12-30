package com.competitionpartner.modules.resume.dto;
import java.time.*;
import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.annotation.JsonDeserialize;
public final class EvidenceAccessDtos {
 private EvidenceAccessDtos(){}
 @Schema(name="EvidenceTaskClaim") public record Claim(@JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedRequestVersion){}
 @Schema(name="EvidenceReviewerTask") public record Task(String id,long contentVersion,String targetKind,long requestVersion,Instant consentedAt,boolean claimed){}
 @Schema(name="EvidenceReviewerQueue") public record Page(List<Task> items,long total,int page,int size){}
 @Schema(name="EvidenceReviewerClaimReceipt") public record Receipt(String requestId,long requestVersion,Instant claimedAt){}
 @Schema(name="EvidenceReviewerContent") public record Content(String title,String categoryCode,String roleText,String resultText,LocalDate startDate,LocalDate endDate){}
 @Schema(name="EvidenceReviewerDetail") public record Detail(Task task,Content content,ExperienceAwardDtos.Award award,List<EvidenceReviewDtos.SelectedFile> files){}
}
