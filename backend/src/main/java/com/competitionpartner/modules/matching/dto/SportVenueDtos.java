package com.competitionpartner.modules.matching.dto;

import com.competitionpartner.modules.matching.dto.SportCatalogDtos.BooleanValue;
import com.competitionpartner.modules.matching.dto.SportCatalogDtos.IntegerValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class SportVenueDtos {
    private SportVenueDtos() {}

    @Schema(name = "SportVenueCreate")
    public record Create(@NotBlank @Size(max = 40) String code,
                         @NotBlank @Size(max = 60) String name,
                         @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "SportVenueNameUpdate")
    public record NameUpdate(
            @NotNull @Positive @JsonDeserialize(using = IntegerValue.class) Long expectedVersion,
            @NotBlank @Size(max = 60) String name,
            @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "SportVenueStateUpdate")
    public record StateUpdate(
            @NotNull @Positive @JsonDeserialize(using = IntegerValue.class) Long expectedVersion,
            @NotNull @JsonDeserialize(using = BooleanValue.class) Boolean enabled,
            @NotBlank @Size(max = 400) String reason) {}

    @Schema(name = "SportVenuePublicVenue")
    public record Venue(String id, String code, String name) {}
    @Schema(name = "SportVenueAdminVenue")
    public record AdminVenue(String id, String cityId, String code, String name,
                                boolean enabled, long version) {}
    @Schema(name = "SportVenuePublicPage")
    public record PublicPage(List<Venue> items, int page, int size, long total) {}
    @Schema(name = "SportVenueAdminPage")
    public record AdminPage(List<AdminVenue> items, int page, int size, long total) {}
}
