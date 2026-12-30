package com.competitionpartner.modules.user.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PersonalSportPositionDtos {
    private PersonalSportPositionDtos() {}

    @Schema(name="PersonalSportPositionMode", enumAsRef=true)
    public enum Mode {
        UNKNOWN, ANY, SELECTED;
        @JsonCreator public static Mode parse(JsonNode node) {
            if (!node.isString()) throw new IllegalArgumentException("位置意愿模式须为字符串");
            return valueOf(node.asText());
        }
    }
    @Schema(name="PersonalSportPositionUpdate")
    public record Update(
            @NotNull @PositiveOrZero @JsonDeserialize(using=PersonalLocationDtos.VersionValue.class) Long expectedVersion,
            @NotNull Mode mode,
            @NotNull @Size(max=5)
            @JsonDeserialize(contentUsing=com.competitionpartner.modules.team.dto.PositionLocationDtos.IdValue.class)
            List<@NotNull String> positionIds) {}

    @Schema(name="PersonalSportPositionItem")
    public record Position(String id, String code, String name, boolean enabled) {}

    @Schema(name="PersonalSportPositionPreference")
    public record Preference(long version, Mode mode, PersonalSportDtos.Sport sport,
                             boolean sportSelected, List<Position> positions) {}
    @Schema(name="PersonalSportPositionPage")
    public record Page(List<Preference> items, int page, int size, long total) {}
}
