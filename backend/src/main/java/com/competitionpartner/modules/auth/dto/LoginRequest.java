package com.competitionpartner.modules.auth.dto;

import jakarta.validation.constraints.*;

public record LoginRequest(
    @NotBlank @Email @Size(max=254) @Pattern(regexp="[\\x21-\\x7E]+") String email,
    @NotBlank @Size(max=72) String password
) {
    public LoginRequest {
        if (email != null) email = email.strip();
    }
}
