package com.competitionpartner.modules.auth.dto;

import jakarta.validation.constraints.*;

public record RevokeSessionsRequest(@NotBlank @Size(max=72) String currentPassword) {}
