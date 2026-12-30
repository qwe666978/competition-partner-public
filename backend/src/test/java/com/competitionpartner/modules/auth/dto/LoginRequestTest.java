package com.competitionpartner.modules.auth.dto;

import com.competitionpartner.modules.user.service.AccountService;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class LoginRequestTest {
    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();

    @AfterAll static void close() {
        FACTORY.close();
    }

    @Test void trimsOnlyTheEmailAndUsesRegistrationNormalization() {
        var request = new LoginRequest("   User+team@Example.test  ", " pass phrase ");
        assertTrue(FACTORY.getValidator().validate(request).isEmpty());
        assertEquals("user+team@example.test", AccountService.normalizeEmail(request.email()));
        assertEquals(" pass phrase ", request.password());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "admin", "captain", "name@", "a b@example.test", "user@例子.test"})
    void rejectsBareNamesAndInvalidAddresses(String value) {
        var request = new LoginRequest(value, "pass phrase");
        assertFalse(FACTORY.getValidator().validateProperty(request, "email").isEmpty());
    }
}
