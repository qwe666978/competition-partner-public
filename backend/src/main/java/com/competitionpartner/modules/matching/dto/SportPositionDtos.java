package com.competitionpartner.modules.matching.dto;

import com.competitionpartner.modules.matching.dto.SportCatalogDtos.BooleanValue;
import com.competitionpartner.modules.matching.dto.SportCatalogDtos.IntegerValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class SportPositionDtos {
    private SportPositionDtos() {}

    @Schema(name = "SportPositionCreate")
    public record Create(@NotBlank @Size(max = 40) String code,
                         @NotBlank @Size(max = 60) String name,
                         @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "SportPositionNameUpdate")
    public record NameUpdate(
            @NotNull @Positive @JsonDeserialize(using = IntegerValue.class) Long expectedVersion,
            @NotBlank @Size(max = 60) String name,
            @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "SportPositionStateUpdate")
    public record StateUpdate(
            @NotNull @Positive @JsonDeserialize(using = IntegerValue.class) Long expectedVersion,
            @NotNull @JsonDeserialize(using = BooleanValue.class) Boolean enabled,
            @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "SportPositionPublicPosition")
    public record Position(String id, String code, String name) {}
    @Schema(name = "SportPositionAdminPosition")
    public record AdminPosition(String id, String sportId, String code, String name,
                                boolean enabled, long version) {}
    @Schema(name = "SportPositionPublicPage")
    public record PublicPage(List<Position> items, int page, int size, long total) {}
    @Schema(name = "SportPositionAdminPage")
    public record AdminPage(List<AdminPosition> items, int page, int size, long total) {}
}
