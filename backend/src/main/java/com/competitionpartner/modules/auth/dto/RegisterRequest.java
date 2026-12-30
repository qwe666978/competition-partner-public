package com.competitionpartner.modules.auth.dto;

import com.competitionpartner.modules.auth.service.PasswordPolicy;
import jakarta.validation.constraints.*;

public record RegisterRequest(
    @NotBlank @Email @Size(max=254) @Pattern(regexp="[\\x21-\\x7E]+",message="请使用标准邮箱地址") String email,
    @NotBlank @Size(min=PasswordPolicy.MIN_CHARACTERS,max=72) String password,
    @NotBlank @Size(max=40) String nickname,
    @NotBlank @Size(max=16) String ageBand) {}
