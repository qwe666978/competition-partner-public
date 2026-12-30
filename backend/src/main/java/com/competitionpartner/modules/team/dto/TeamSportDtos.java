package com.competitionpartner.modules.team.dto;
import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;
public final class TeamSportDtos {
 private TeamSportDtos() {}
 @Schema(name="TeamSportMode") public enum Mode { UNKNOWN,SELECTED;
  @JsonCreator public static Mode parse(JsonNode value){if(!value.isString())throw new IllegalArgumentException("运动项目模式须为字符串");return valueOf(value.asText());}
 }
 @Schema(name="TeamSportUpdate") public record Update(@NotNull @Positive @JsonDeserialize(using=com.competitionpartner.modules.user.dto.PersonalLocationDtos.VersionValue.class) Long expectedVersion,@NotNull Mode mode,@Schema(nullable=true) @JsonDeserialize(using=PositionLocationDtos.IdValue.class) String sportId) {}
 @Schema(name="TeamSportItem") public record Sport(String id,String code,String name,boolean enabled) {}
 @Schema(name="TeamSportRule") public record Rule(Mode mode,@Schema(nullable=true) Sport sport) {}
 @Schema(name="TeamSportDraft") public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,Rule sportRequirement) {}
}
