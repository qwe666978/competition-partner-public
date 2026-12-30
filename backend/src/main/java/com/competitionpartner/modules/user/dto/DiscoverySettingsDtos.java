package com.competitionpartner.modules.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class DiscoverySettingsDtos {
    private DiscoverySettingsDtos() {}
    @Schema(name="DiscoverySettings")
    public record Settings(boolean enabled,long version) {}
    @Schema(name="DiscoverySettingsUpdate")
    public record Update(@NotNull @PositiveOrZero Long expectedVersion,
                         @NotNull @JsonDeserialize(using=EnabledDeserializer.class) Boolean enabled) {}

    /** Privacy permission must be an explicit JSON boolean, not a coerced string or number. */
    public static final class EnabledDeserializer extends ValueDeserializer<Boolean> {
        @Override public Boolean deserialize(JsonParser parser,DeserializationContext context) throws JacksonException {
            if(parser.currentToken()==JsonToken.VALUE_TRUE)return true;
            if(parser.currentToken()==JsonToken.VALUE_FALSE)return false;
            return context.reportInputMismatch(Boolean.class,"Expected an explicit JSON boolean");
        }
    }
}
