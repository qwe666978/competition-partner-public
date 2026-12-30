package com.competitionpartner.modules.auth.service;

import com.competitionpartner.common.ApiException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.HttpStatus;

public final class PasswordPolicy {
    public static final int MIN_CHARACTERS = 6;
    private static final int MAX_UTF8_BYTES = 72;

    private PasswordPolicy() {}

    public static void validate(String password) {
        // 下限按 Unicode 码点计算，上限按 BCrypt 实际接收的字节数计算，不限制字符组合。
        if (password == null || password.isBlank()
                || password.codePointCount(0, password.length()) < MIN_CHARACTERS
                || password.getBytes(StandardCharsets.UTF_8).length > MAX_UTF8_BYTES) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PASSWORD_POLICY",
                "密码至少 " + MIN_CHARACTERS + " 个字符，不能全为空白，UTF-8 编码不超过 " + MAX_UTF8_BYTES + " 字节");
        }
    }
}
