package com.utn.corralon.validation;

import com.utn.corralon.features.auth.RegisterRequestDTO;
import com.utn.corralon.features.auth.ResetPasswordRequestDTO;
import com.utn.corralon.features.user.dto.ChangePasswordDTO;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.dto.UserUpdateDTO;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Politica de contrasenas nuevas: 8 a 72 caracteres, al menos una letra y un numero. Sin mayusculas ni simbolos. */
class PasswordPolicyTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private boolean resetAccepts(String password) {
        ResetPasswordRequestDTO dto = ResetPasswordRequestDTO.builder().token("t").newPassword(password).build();
        return validator.validate(dto).isEmpty();
    }

    @Test
    void aSevenCharacterPassword_isRejected_evenWithLettersAndNumbers() {
        assertThat(resetAccepts("abcdef1")).isFalse();
    }

    @Test
    void eightCharactersWithLettersAndNumbers_isAccepted() {
        assertThat(resetAccepts("abcdefg1")).isTrue();
        assertThat(resetAccepts("clave1234")).isTrue();
    }

    @Test
    void withoutNumbers_isRejected() {
        assertThat(resetAccepts("sololetrasaqui")).isFalse();
    }

    @Test
    void withoutLetters_isRejected() {
        assertThat(resetAccepts("1234567890")).isFalse();
        assertThat(resetAccepts("12345678!?")).isFalse();
    }

    @Test
    void uppercaseAndSymbolsAreNotRequired() {
        assertThat(resetAccepts("todominuscula1")).isTrue();
    }

    @Test
    void accentedAndForeignLettersCountAsLetters() {
        assertThat(resetAccepts("contraseña1")).isTrue();
        assertThat(resetAccepts("ñandú1234")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"٣٤٥٦٧٨٩٠", "１２３４５６７８"})
    void onlyAsciiDigitsCountAsNumbers(String nonAsciiDigits) {
        // Letras + digitos que no son 0-9: la politica exige 0-9 (igual que el frontend).
        assertThat(PasswordPolicyValidator.meetsPolicy("abcdefgh" + nonAsciiDigits)).isFalse();
    }

    @Test
    void theLengthAndByteLimitsStillApply() {
        assertThat(resetAccepts("a1".repeat(36))).isTrue();      // 72 caracteres
        assertThat(resetAccepts("a1".repeat(36) + "b")).isFalse(); // 73
        assertThat(resetAccepts("ñ1".repeat(30))).isFalse();      // 60 caracteres pero 90 bytes
    }

    @Test
    void theSamePolicyAppliesWhereverANewPasswordIsChosen() {
        assertThat(validator.validate(RegisterRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30)).name("Ana").lastName("Lopez")
                .email("a@test.com").password("sololetras").build())).isNotEmpty();
        assertThat(validator.validate(ChangePasswordDTO.builder().currentPassword("x")
                .newPassword("12345678").build())).isNotEmpty();
        assertThat(validator.validate(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30)).name("Ana").lastName("Lopez")
                .email("a@test.com").password("12345678").build())
                .stream().anyMatch(v -> v.getPropertyPath().toString().equals("password"))).isTrue();
        assertThat(validator.validate(UserUpdateDTO.builder().name("Ana").lastName("Lopez")
                .email("a@test.com").password("12345678").build())
                .stream().anyMatch(v -> v.getPropertyPath().toString().equals("password"))).isTrue();
    }

    @Test
    void anOptionalPasswordOnEditingMayBeAbsent() {
        assertThat(validator.validate(UserUpdateDTO.builder().name("Ana").lastName("Lopez")
                .email("a@test.com").build())
                .stream().anyMatch(v -> v.getPropertyPath().toString().equals("password"))).isFalse();
    }

    @Test
    void theValidatorTreatsNullAsValid_becauseNotBlankHandlesIt() {
        assertThat(new PasswordPolicyValidator().isValid(null, null)).isTrue();
    }
}
