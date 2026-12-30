package com.competitionpartner.modules.matching.dto;

import com.competitionpartner.modules.matching.dto.GameCatalogDtos.BooleanValue;
import com.competitionpartner.modules.matching.dto.GameCatalogDtos.IntegerValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class GamePlatformDtos {
    private GamePlatformDtos() {}

    @Schema(name = "GamePlatformCreate")
    public record Create(@NotBlank @Size(max = 40) String code,
                         @NotBlank @Size(max = 60) String name,
                         @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "GamePlatformNameUpdate")
    public record NameUpdate(
            @NotNull @Positive @JsonDeserialize(using = IntegerValue.class) Long expectedVersion,
            @NotBlank @Size(max = 60) String name,
            @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "GamePlatformStateUpdate")
    public record StateUpdate(
            @NotNull @Positive @JsonDeserialize(using = IntegerValue.class) Long expectedVersion,
            @NotNull @JsonDeserialize(using = BooleanValue.class) Boolean enabled,
            @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "GamePlatformPublicPlatform")
    public record Platform(String id, String code, String name) {}
    @Schema(name = "GamePlatformAdminPlatform")
    public record AdminPlatform(String id, String gameId, String code, String name,
                                boolean enabled, long version) {}
    @Schema(name = "GamePlatformPublicPage")
    public record PublicPage(List<Platform> items, int page, int size, long total) {}
    @Schema(name = "GamePlatformAdminPage")
    public record AdminPage(List<AdminPlatform> items, int page, int size, long total) {}
}
