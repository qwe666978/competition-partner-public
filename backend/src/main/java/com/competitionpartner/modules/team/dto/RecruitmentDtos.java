package com.competitionpartner.modules.team.dto;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import com.fasterxml.jackson.annotation.JsonInclude;

public final class RecruitmentDtos {
 private RecruitmentDtos(){}
 @Schema(name="RecruitmentRevisionRequest") public record Revise(@NotNull @Positive Long expectedVersion){}
 @Schema(name="RecruitmentRevisionReceipt") public record RevisionReceipt(String teamId,long version,String baseSubmissionId){}
 @Schema(name="RecruitmentSkillRequirement")
 public record Skill(@NotNull @Positive Long skillId,@Min(1) @Max(5) int requiredLevel,@Min(1) @Max(10) int importance,@NotNull Boolean hardRequired){}
 @Schema(name="RecruitmentPositionInput")
 public record Position(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String code,@NotBlank @Size(max=100) String title,
    @Min(1) @Max(100) int targetCount,@Size(max=1000) String requirementsText,@NotNull @Size(max=20) List<@NotNull @Valid Skill> skills){}
 @Schema(name="RecruitmentSaveRequest")
 public record Save(@NotNull @Positive Long expectedVersion,@NotNull @Valid TeamDtos.Create content,
    @NotBlank @Pattern(regexp="ONLINE|OFFLINE|HYBRID") String cooperationMode,@Size(max=100) String cityText,
    @NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String captainPositionCode,
    @NotNull @Size(min=1,max=20) List<@NotNull @Valid Position> positions,
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    @Size(max=20) List<@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String> omittedPositionCodes){}
 @Schema(name="RecruitmentPositionItem")
 public record Item(String id,String code,String title,int targetCount,
    @Schema(description="读取快照时该岗位的有效成员数，含占该岗位的队长；不是官方报名人数",accessMode=Schema.AccessMode.READ_ONLY) int memberCount,
    String requirementsText,List<Skill> skills){}
 @Schema(name="RecruitmentDraft")
 public record Draft(TeamDtos.Detail team,String cooperationMode,String cityText,String captainPositionCode,List<Item> positions,
    @Schema(description="仅当前队长可读的未正式退役工作稿停用岗位，可按原编码恢复",accessMode=Schema.AccessMode.READ_ONLY) List<Item> omittedPositions){}
}
