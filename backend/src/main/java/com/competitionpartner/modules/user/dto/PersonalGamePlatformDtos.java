package com.competitionpartner.modules.user.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PersonalGamePlatformDtos {
    private PersonalGamePlatformDtos() {}

    @Schema(name="PersonalGamePlatformMode", enumAsRef=true)
    public enum Mode {
        UNKNOWN, NONE, SELECTED;
        @JsonCreator public static Mode parse(JsonNode node) {
            if (!node.isString()) throw new IllegalArgumentException("平台意愿模式须为字符串");
            return valueOf(node.asText());
        }
    }
    @Schema(name="PersonalGamePlatformUpdate")
    public record Update(
            @NotNull @PositiveOrZero @JsonDeserialize(using=PersonalLocationDtos.VersionValue.class) Long expectedVersion,
            @NotNull Mode mode,
            @NotNull @Size(max=5)
            @JsonDeserialize(contentUsing=com.competitionpartner.modules.team.dto.PositionLocationDtos.IdValue.class)
            List<@NotNull String> platformIds) {}

    @Schema(name="PersonalGamePlatformItem")
    public record Platform(String id, String code, String name, boolean enabled) {}

    @Schema(name="PersonalGamePlatformPreference")
    public record Preference(long version, Mode mode, PersonalGameDtos.Game game,
                             boolean gameSelected, List<Platform> platforms) {}
    @Schema(name="PersonalGamePlatformPage")
    public record Page(List<Preference> items, int page, int size, long total) {}
}
