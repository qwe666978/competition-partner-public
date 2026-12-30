package com.competitionpartner.modules.user.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PersonalLocationDtos {
    private PersonalLocationDtos() {}
    @Schema(description="UNKNOWN未填写；ANY_CITY不限城市；SELECTED_CITIES接受1至5个城市；合作意愿不是常住地，不从旧文字推断")
    public enum Mode {
        UNKNOWN, ANY_CITY, SELECTED_CITIES;
        @JsonCreator public static Mode parse(JsonNode value) {
            if(!value.isString())throw new IllegalArgumentException("城市模式须为明确字符串");
            return valueOf(value.asText());
        }
    }
    @Schema(name="PersonalLocationUpdate")
    public record Update(@NotNull @PositiveOrZero @JsonDeserialize(using=VersionValue.class) Long expectedVersion,
                         @NotNull Mode mode,
                         @NotNull @Size(max=5) @JsonDeserialize(contentUsing=com.competitionpartner.modules.team.dto.PositionLocationDtos.IdValue.class) java.util.List<@NotNull String> cityIds,
                         @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean useForMatching,
                         @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean displaySummary) {}
    @Schema(name="PersonalLocationPreference")
    public record Preference(@Schema(accessMode=Schema.AccessMode.READ_ONLY) long version,Mode mode,java.util.List<City> cities,java.util.List<String> unavailableCityIds,
                             boolean useForMatching,boolean displaySummary) {}
    @Schema(name="PersonalLocationCity")
    public record City(String id,String regionName,String cityName) {}
    public static final class BooleanValue extends ValueDeserializer<Boolean> {
        @Override public Boolean deserialize(JsonParser parser,DeserializationContext context) {
            if(parser.currentToken()==JsonToken.VALUE_TRUE)return true;
            if(parser.currentToken()==JsonToken.VALUE_FALSE)return false;
            return context.reportInputMismatch(Boolean.class,"Expected an explicit JSON boolean");
        }
    }
    public static final class VersionValue extends ValueDeserializer<Long> {
        @Override public Long deserialize(JsonParser parser,DeserializationContext context) {
            if(parser.currentToken()!=JsonToken.VALUE_NUMBER_INT)return context.reportInputMismatch(Long.class,"Expected an integer version");
            return parser.getLongValue();
        }
    }
}
