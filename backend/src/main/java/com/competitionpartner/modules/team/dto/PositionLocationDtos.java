package com.competitionpartner.modules.team.dto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PositionLocationDtos {
    private PositionLocationDtos() {}
    public enum Mode { UNKNOWN, ANY_CITY, SELECTED_CITIES }
    @Schema(name="PositionLocationCity")
    public record City(String id,String regionName,String cityName) {}
    @Schema(name="PositionLocationRule")
    public record Rule(Mode mode,List<City> cities) {public Rule{cities=List.copyOf(cities);}}
    @Schema(name="PositionLocationInput")
    public record PositionInput(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String positionCode,
        @NotNull @JsonDeserialize(using=ModeValue.class) Mode mode,
        @NotNull @Size(max=5) @JsonDeserialize(contentUsing=IdValue.class) List<@NotNull @Pattern(regexp="[1-9][0-9]{0,18}") String> cityIds) {}
    @Schema(name="PositionLocationUpdate")
    public record Update(@NotNull @Positive @JsonDeserialize(using=com.competitionpartner.modules.matching.dto.CityCatalogDtos.IntegerValue.class) Long expectedVersion,
        @NotNull @Size(min=1,max=20) List<@NotNull @Valid PositionInput> positions) {}
    @Schema(name="PositionLocationDraftItem")
    public record Item(String positionId,String positionCode,String title,Rule locationRequirement,List<String> unavailableCityIds) {}
    @Schema(name="PositionLocationDraft")
    public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,List<Item> positions) {}
    public static final class ModeValue extends ValueDeserializer<Mode> {
        @Override public Mode deserialize(JsonParser p,DeserializationContext c){if(p.currentToken()!=JsonToken.VALUE_STRING)return c.reportInputMismatch(Mode.class,"Expected location mode");try{return Mode.valueOf(p.getString());}catch(IllegalArgumentException e){return c.reportInputMismatch(Mode.class,"Unknown location mode");}}
    }
    public static final class IdValue extends ValueDeserializer<String> {
        @Override public String deserialize(JsonParser p,DeserializationContext c){if(p.currentToken()!=JsonToken.VALUE_STRING)return c.reportInputMismatch(String.class,"Expected city ID string");return p.getString();}
    }
}
