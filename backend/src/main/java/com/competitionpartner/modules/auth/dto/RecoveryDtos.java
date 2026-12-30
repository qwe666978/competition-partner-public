package com.competitionpartner.modules.auth.dto;

import jakarta.validation.constraints.*;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;
import java.time.Instant;

public final class RecoveryDtos {
    private RecoveryDtos() {}
    public enum Method { OFFLINE, RESET }
    public record Capabilities(boolean emailAvailable) {}
    public record Status(boolean emailAvailable,boolean verified,Instant recoveryExpiresAt) {}
    public record Issued(String code,Instant expiresAt) {}
    public record Confirm(@NotBlank @Size(max=72) String currentPassword,@NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed) {}
    public record Address(@NotBlank @Email @Size(max=254) String email) {}
    public record Proof(@NotBlank @Size(max=128) String code) {}
    public record Reset(@NotBlank @Email @Size(max=254) String email,@NotNull Method method,
                        @NotBlank @Size(max=128) String code,@NotBlank @Size(max=72) String newPassword) {}
}
