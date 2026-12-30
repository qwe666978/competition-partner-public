package com.competitionpartner.modules.user.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PersonalCooperationDtos {
    private PersonalCooperationDtos() {}
    @Schema(description="UNKNOWN未填写；ONLINE_ONLY仅接受线上；OFFLINE_ONLY仅接受线下；BOTH_ACCEPTED两种都接受，包含愿意配合两者都必须的岗位。不从旧描述推断")
    public enum Mode {
        UNKNOWN, ONLINE_ONLY, OFFLINE_ONLY, BOTH_ACCEPTED;
        @JsonCreator public static Mode parse(JsonNode value) {
            if(!value.isString())throw new IllegalArgumentException("合作方式须为明确字符串");
            return valueOf(value.asText());
        }
    }
    @Schema(name="PersonalCooperationUpdate")
    public record Update(@NotNull @PositiveOrZero @JsonDeserialize(using=VersionValue.class) Long expectedVersion,
                         @NotNull Mode mode,
                         @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean useForMatching,
                         @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean displaySummary) {}
    @Schema(name="PersonalCooperationPreference")
    public record Preference(@Schema(accessMode=Schema.AccessMode.READ_ONLY) long version,Mode mode,
                             boolean useForMatching,boolean displaySummary) {}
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
