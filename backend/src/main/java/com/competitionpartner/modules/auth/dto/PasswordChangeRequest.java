package com.competitionpartner.modules.auth.dto;

import com.competitionpartner.modules.auth.service.PasswordPolicy;
import jakarta.validation.constraints.*;

public record PasswordChangeRequest(@NotBlank @Size(max=72) String currentPassword,
                                    @NotBlank @Size(min=PasswordPolicy.MIN_CHARACTERS,max=72) String newPassword) {}
