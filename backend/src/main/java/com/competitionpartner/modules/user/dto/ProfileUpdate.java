package com.competitionpartner.modules.user.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record ProfileUpdate(
    @NotBlank @Size(max=40) String nickname,
    @Size(max=100) String school, @Size(max=100) String major,
    @Size(max=30) String cityCode, @Size(max=500) String bio,
    @Size(max=200) String background,
    @NotNull @PositiveOrZero Long expectedVersion) {}
