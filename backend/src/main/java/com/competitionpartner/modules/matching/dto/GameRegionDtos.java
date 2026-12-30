package com.competitionpartner.modules.matching.dto;

import com.competitionpartner.modules.matching.dto.GameCatalogDtos.BooleanValue;
import com.competitionpartner.modules.matching.dto.GameCatalogDtos.IntegerValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class GameRegionDtos {
    private GameRegionDtos() {}

    @Schema(name = "GameRegionCreate")
    public record Create(@NotBlank @Size(max = 40) String code,
                         @NotBlank @Size(max = 60) String name,
                         @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "GameRegionNameUpdate")
    public record NameUpdate(
            @NotNull @Positive @JsonDeserialize(using = IntegerValue.class) Long expectedVersion,
            @NotBlank @Size(max = 60) String name,
            @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "GameRegionStateUpdate")
    public record StateUpdate(
            @NotNull @Positive @JsonDeserialize(using = IntegerValue.class) Long expectedVersion,
            @NotNull @JsonDeserialize(using = BooleanValue.class) Boolean enabled,
            @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "GameRegionPublicRegion")
    public record Region(String id, String code, String name) {}
    @Schema(name = "GameRegionAdminRegion")
    public record AdminRegion(String id, String gameId, String platformId, String code, String name,
                                boolean enabled, long version) {}
    @Schema(name = "GameRegionPublicPage")
    public record PublicPage(List<Region> items, int page, int size, long total) {}
    @Schema(name = "GameRegionAdminPage")
    public record AdminPage(List<AdminRegion> items, int page, int size, long total) {}
}
