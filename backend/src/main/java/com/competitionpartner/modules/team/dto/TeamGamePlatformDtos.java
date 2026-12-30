package com.competitionpartner.modules.team.dto;
import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;
public final class TeamGamePlatformDtos {
 private TeamGamePlatformDtos() {}
 @Schema(name="TeamGamePlatformMode") public enum Mode { UNKNOWN,SELECTED;
  @JsonCreator public static Mode parse(JsonNode value){if(!value.isString())throw new IllegalArgumentException("电竞平台模式须为字符串");return valueOf(value.asText());}
 }
 @Schema(name="TeamGamePlatformUpdate") public record Update(@NotNull @Positive @JsonDeserialize(using=com.competitionpartner.modules.user.dto.PersonalLocationDtos.VersionValue.class) Long expectedVersion,@NotNull Mode mode,@Schema(nullable=true) @JsonDeserialize(using=PositionLocationDtos.IdValue.class) String platformId) {}
 @Schema(name="TeamGamePlatformItem") public record Platform(String id,String gameId,String code,String name,boolean enabled) {}
 @Schema(name="TeamGamePlatformRule") public record Rule(Mode mode,@Schema(nullable=true) Platform platform) {}
 @Schema(name="TeamGamePlatformDraft") public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,Rule gamePlatformRequirement) {}
}
