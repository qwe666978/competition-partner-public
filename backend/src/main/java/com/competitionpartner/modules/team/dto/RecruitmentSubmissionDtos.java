package com.competitionpartner.modules.team.dto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
public final class RecruitmentSubmissionDtos {
 private RecruitmentSubmissionDtos(){}
 @Schema(name="RecruitmentSubmitRequest")
 public record Submit(@NotNull @Positive Long expectedVersion,@NotNull @AssertTrue Boolean eligibilityAcknowledged){}
 @Schema(name="RecruitmentWithdrawRequest")
 public record Withdraw(@NotNull @Positive Long expectedVersion,@NotBlank @Size(max=800) String reason){}
 @Schema(name="RecruitmentSubmissionReceipt")
 public record Receipt(String id,String teamId,long teamVersion,String state){}
 @Schema(name="RecruitmentSubmissionItem")
 public record Item(String id,long submittedVersion,String state,Instant createdAt,Instant closedAt){}
 @Schema(name="RecruitmentSubmissionPage")
 public record Page(List<Item> items,int page,int size,long total){}
 @Schema(name="RecruitmentSnapshotSkill")
 public record Skill(String skillId,String name,String domain,int requiredLevel,int importance,boolean hardRequired){}
 @Schema(name="RecruitmentSnapshotPosition")
 public record Position(String id,String code,String title,int targetCount,String requirementsText,List<Skill> skills,PositionTimeDtos.Rule timeRequirement,PositionCooperationDtos.Mode cooperationRequirement,PositionLocationDtos.Rule locationRequirement,PositionExperienceDtos.Rule experienceRequirement,PositionSportDtos.Rule sportPositionRequirement,PositionSportLevelDtos.Rule sportLevelRequirement,
  @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
  com.competitionpartner.modules.matching.dto.EsportsDtos.Requirement esportsRequirement){}
 @Schema(name="RecruitmentSnapshot")
 public record Snapshot(String id,String teamId,String scopeId,String competitionRevisionId,long submittedVersion,String state,
  String name,String goal,int capacity,Instant recruitmentDeadline,String cooperationMode,String cityText,String captainPositionCode,
  Instant createdAt,Instant closedAt,String closeReason,List<Position> positions,TeamMatchingDtos.Tags matching,TeamScheduleDtos.Schedule schedule,TeamSportDtos.Rule sportRequirement,TeamSportVenueDtos.Rule sportVenueRequirement,TeamGameDtos.Rule gameRequirement,TeamGamePlatformDtos.Rule gamePlatformRequirement,TeamGameRegionDtos.Rule gameRegionRequirement){}
}
