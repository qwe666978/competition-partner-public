package com.competitionpartner.modules.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

public final class InvitationSettingsDtos {
    private InvitationSettingsDtos() {}
    @Schema(name="InvitationSettings")
    public record Settings(boolean enabled,long version) {}
    @Schema(name="InvitationSettingsUpdate")
    public record Update(@NotNull @PositiveOrZero Long expectedVersion,@NotNull Boolean enabled) {}
}
