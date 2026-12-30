package com.competitionpartner.modules.team.dto;
import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;
public final class TeamGameDtos {
 private TeamGameDtos() {}
 @Schema(name="TeamGameMode") public enum Mode { UNKNOWN,SELECTED;
  @JsonCreator public static Mode parse(JsonNode value){if(!value.isString())throw new IllegalArgumentException("电竞游戏模式须为字符串");return valueOf(value.asText());}
 }
 @Schema(name="TeamGameUpdate") public record Update(@NotNull @Positive @JsonDeserialize(using=com.competitionpartner.modules.user.dto.PersonalLocationDtos.VersionValue.class) Long expectedVersion,@NotNull Mode mode,@Schema(nullable=true) @JsonDeserialize(using=PositionLocationDtos.IdValue.class) String gameId) {}
 @Schema(name="TeamGameItem") public record Game(String id,String code,String name,boolean enabled) {}
 @Schema(name="TeamGameRule") public record Rule(Mode mode,@Schema(nullable=true) Game game) {}
 @Schema(name="TeamGameDraft") public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,Rule gameRequirement) {}
}
