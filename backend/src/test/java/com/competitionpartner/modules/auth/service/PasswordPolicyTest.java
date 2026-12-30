package com.competitionpartner.modules.auth.service;

import com.competitionpartner.common.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.junit.jupiter.api.Assertions.*;

class PasswordPolicyTest {
    @ParameterizedTest(name="accepts six characters, case {index}")
    @ValueSource(strings={"834705","abcdef","!@#$%^","x5_7+b","甲乙丙丁戊己","😀😀😀😀😀😀"})
    void acceptsEachCharacterTypeOnItsOwn(String password) {
        assertDoesNotThrow(() -> PasswordPolicy.validate(password));
    }
    @ParameterizedTest(name="rejects insufficient or blank input, case {index}")
    @ValueSource(strings={"short","12345","😀😀😀😀😀","      "})
    void rejectsShortOrBlankPassword(String password) {
        assertThrows(ApiException.class, () -> PasswordPolicy.validate(password));
    }
    @Test void acceptsLongPassphrase() { assertDoesNotThrow(()->PasswordPolicy.validate("a memorable passphrase")); }
    @Test void rejectsBcryptUtf8Truncation() { assertThrows(ApiException.class,()->PasswordPolicy.validate("密".repeat(25))); }
    @Test void accepts72ByteBoundary() { assertDoesNotThrow(()->PasswordPolicy.validate("密".repeat(24))); }
}
