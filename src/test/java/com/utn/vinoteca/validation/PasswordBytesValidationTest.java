package com.utn.vinoteca.validation;

import com.utn.vinoteca.features.auth.ResetPasswordRequestDTO;
import com.utn.vinoteca.features.user.dto.ChangePasswordDTO;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BCrypt admite 72 bytes, no 72 caracteres. 40 letras "n" con tilde son 40
 * caracteres pero 80 bytes.
 */
class PasswordBytesValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void start() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void stop() {
        factory.close();
    }

    private boolean accepts(String password) {
        ChangePasswordDTO dto = new ChangePasswordDTO("actual", password);

        return validator.validate(dto).isEmpty();
    }

    @Test
    void acceptsAsciiUpToSeventyTwoCharacters() {
        assertThat(accepts("a".repeat(71) + "1")).isTrue();
        assertThat(accepts("a".repeat(7) + "1")).isTrue();
    }

    @Test
    void rejectsAsciiOverSeventyTwoOrUnderEight() {
        assertThat(accepts("a".repeat(73))).isFalse();
        assertThat(accepts("a".repeat(6) + "1")).isFalse();
    }

    @Test
    void rejectsShortTextWhoseBytesExceedTheBcryptLimit() {
        // 40 caracteres, 80 bytes: pasa el limite de caracteres pero no el de bytes.
        assertThat(accepts("\u00f1".repeat(39) + "1")).isFalse();
    }

    @Test
    void acceptsMultibyteTextWithinTheLimit() {
        // 36 caracteres, 72 bytes justos.
        assertThat(accepts("\u00f1".repeat(35) + "1")).isTrue();
    }

    @Test
    void appliesToThePasswordResetToo() {
        ResetPasswordRequestDTO dto = new ResetPasswordRequestDTO("token", "\u00f1".repeat(39) + "1");

        assertThat(validator.validate(dto)).isNotEmpty();
    }
}
