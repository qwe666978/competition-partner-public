package com.competitionpartner.modules.user.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PersonalGameRegionDtos {
    private PersonalGameRegionDtos() {}

    @Schema(name="PersonalGameRegionMode", enumAsRef=true)
    public enum Mode {
        UNKNOWN, NONE, SELECTED;
        @JsonCreator public static Mode parse(JsonNode node) {
            if (!node.isString()) throw new IllegalArgumentException("区服意愿模式须为字符串");
            return valueOf(node.asText());
        }
    }
    @Schema(name="PersonalGameRegionUpdate")
    public record Update(
            @NotNull @PositiveOrZero @JsonDeserialize(using=PersonalLocationDtos.VersionValue.class) Long expectedVersion,
            @NotNull Mode mode,
            @NotNull @Size(max=5)
            @JsonDeserialize(contentUsing=com.competitionpartner.modules.team.dto.PositionLocationDtos.IdValue.class)
            List<@NotNull String> regionIds) {}

    @Schema(name="PersonalGameRegionItem")
    public record Region(String id, String code, String name, boolean enabled) {}

    @Schema(name="PersonalGameRegionParentPlatform")
    public record Parent(String id,String gameId,String code,String name,boolean enabled) {}
    @Schema(name="PersonalGameRegionPreference")
    public record Preference(long version, Mode mode, Parent platform,
                             boolean platformSelected, List<Region> regions) {}
    @Schema(name="PersonalGameRegionPage")
    public record Page(List<Preference> items, int page, int size, long total) {}
}
