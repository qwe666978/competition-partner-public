package com.competitionpartner.modules.team.dto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import com.fasterxml.jackson.annotation.JsonCreator;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;
public final class PositionExperienceDtos {
 private PositionExperienceDtos() {}
 public enum Mode {UNKNOWN,UNLIMITED,EXPECTED;
  @JsonCreator public static Mode parse(JsonNode v){if(!v.isString())throw new IllegalArgumentException("Expected explicit experience mode");return valueOf(v.asText());}}
 @Schema(name="PositionExperienceRule")
 public record Rule(@NotNull Mode mode,@Min(1) @Max(20) @JsonDeserialize(using=CountValue.class) Integer expectedCount) {}
 @Schema(name="PositionExperienceInput")
 public record PositionInput(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String positionCode,@NotNull @Valid Rule experienceRequirement) {}
 @Schema(name="PositionExperienceUpdate")
 public record Update(@NotNull @Positive Long expectedVersion,@NotNull @Size(min=1,max=20) List<@NotNull @Valid PositionInput> positions) {}
 @Schema(name="PositionExperienceDraftItem")
 public record Item(String positionId,String positionCode,String title,Rule experienceRequirement) {}
 @Schema(name="PositionExperienceDraft")
 public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,List<Item> positions) {}
 public static final class CountValue extends ValueDeserializer<Integer>{
  @Override public Integer deserialize(JsonParser p,DeserializationContext c){if(p.currentToken()!=JsonToken.VALUE_NUMBER_INT)return c.reportInputMismatch(Integer.class,"Expected integer count");return p.getIntValue();}}
}
