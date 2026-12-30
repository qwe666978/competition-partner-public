package com.competitionpartner.modules.matching.dto;

import com.competitionpartner.modules.matching.dto.SportCatalogDtos.BooleanValue;
import com.competitionpartner.modules.matching.dto.SportCatalogDtos.IntegerValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class SportLevelScaleDtos {
    private SportLevelScaleDtos() {}

    @Schema(name = "SportLevelScaleLevelInput")
    public record LevelInput(@NotBlank @Size(max = 40) String code,
                             @NotBlank @Size(max = 60) String name) {}

    @Schema(name = "SportLevelScaleCreate")
    public record Create(@NotBlank @Size(max = 40) String code,
                         @NotBlank @Size(max = 60) String name,
                         @NotNull @Size(min = 2, max = 20) List<@NotNull @Valid LevelInput> levels,
                         @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "SportLevelScaleStateUpdate")
    public record StateUpdate(
            @NotNull @Positive @JsonDeserialize(using = IntegerValue.class) Long expectedVersion,
            @NotNull @JsonDeserialize(using = BooleanValue.class) Boolean enabled,
            @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "SportLevelScaleLevel")
    public record Level(int index, String code, String name) {}

    @Schema(name = "SportLevelScaleSummary")
    public record Summary(String id, String sportId, String code, String name,
                          int levelCount, boolean enabled, long version) {}

    @Schema(name = "SportLevelScaleDetail")
    public record Detail(String id, String sportId, String code, String name,
                         int levelCount, boolean enabled, long version, List<Level> levels) {}

    @Schema(name = "SportLevelScaleAdminPage")
    public record AdminPage(List<Summary> items, int page, int size, long total) {}
}
