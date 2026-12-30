package com.competitionpartner.modules.user.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.competitionpartner.modules.matching.dto.SportCatalogDtos.BooleanValue;
import com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.Level;
import com.competitionpartner.modules.team.dto.PositionLocationDtos.IdValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PersonalSportLevelDtos {
    private PersonalSportLevelDtos() {}
    @Schema(name = "PersonalSportLevelMode", enumAsRef = true)
    public enum Mode {
        UNKNOWN, SELECTED;
        @JsonCreator public static Mode parse(JsonNode value) {
            if (!value.isString()) throw new IllegalArgumentException("水平模式须为字符串");
            return valueOf(value.asText());
        }
    }
    @Schema(name = "PersonalSportLevelUpdate")
    public record Update(
            @NotNull @PositiveOrZero @JsonDeserialize(using = PersonalLocationDtos.VersionValue.class) Long expectedVersion,
            @NotNull Mode mode,
            @JsonDeserialize(using = IdValue.class) String scaleId,
            @JsonDeserialize(using = IndexValue.class) Integer levelIndex,
            @NotNull @JsonDeserialize(using = BooleanValue.class) Boolean confirmed) {}

    @Schema(name = "PersonalSportLevelChoice")
    public record Choice(String scaleId, String scaleCode, String scaleName, boolean scaleEnabled, Level level) {}
    @Schema(name = "PersonalSportLevelPreference")
    public record Preference(long version, Mode mode, PersonalSportDtos.Sport sport,
                             boolean sportSelected, Choice selection) {}
    @Schema(name = "PersonalSportLevelPage")
    public record Page(List<Preference> items, int page, int size, long total) {}
    @Schema(name = "PersonalSportLevelAvailableScale")
    public record Scale(String id, String code, String name, List<Level> levels) {}
    @Schema(name = "PersonalSportLevelAvailable")
    public record Available(String sportId, Scale scale) {}

    public static final class IndexValue extends ValueDeserializer<Integer> {
        @Override public Integer deserialize(JsonParser parser, DeserializationContext context) {
            if (parser.currentToken() != JsonToken.VALUE_NUMBER_INT)
                return context.reportInputMismatch(Integer.class, "Expected integer level index");
            return parser.getIntValue();
        }
    }
}
