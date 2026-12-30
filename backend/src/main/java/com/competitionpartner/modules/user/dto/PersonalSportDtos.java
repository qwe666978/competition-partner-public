package com.competitionpartner.modules.user.dto;
import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;
import io.swagger.v3.oas.annotations.media.Schema;
public final class PersonalSportDtos {
 private PersonalSportDtos() {}
 @Schema(name="PersonalSportMode") public enum Mode {
  UNKNOWN,NONE,SELECTED;
  @JsonCreator public static Mode parse(JsonNode node){if(!node.isString())throw new IllegalArgumentException("运动意愿模式须为字符串");return valueOf(node.asText());}
 }
 @Schema(name="PersonalSportUpdate") public record Update(@NotNull @PositiveOrZero @JsonDeserialize(using=PersonalLocationDtos.VersionValue.class) Long expectedVersion,
  @NotNull Mode mode,@NotNull @Size(max=5) @JsonDeserialize(contentUsing=com.competitionpartner.modules.team.dto.PositionLocationDtos.IdValue.class) List<@NotNull String> sportIds) {}
 @Schema(name="PersonalSportItem") public record Sport(String id,String code,String name,boolean enabled) {}
 @Schema(name="PersonalSportPreference") public record Preference(long version,Mode mode,List<Sport> sports) {}
}
