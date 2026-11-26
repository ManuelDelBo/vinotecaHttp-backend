package com.utn.corralon.validation;

import com.utn.corralon.features.auth.RegisterRequestDTO;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Mayoria de edad: se compara la fecha completa (dia y mes), no solo los anios. */
class AdultBirthDateValidatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

    private static String problem(LocalDate birthDate) {
        return AdultBirthDateValidator.problemWith(birthDate, TODAY, 18);
    }

    @Test
    void aPersonWhoTurns18Today_isAccepted() {
        assertThat(problem(LocalDate.of(2008, 6, 15))).isNull();
    }

    @Test
    void aPersonWhoTurns18Tomorrow_isRejected_evenThoughTheYearDifferenceIs18() {
        assertThat(problem(LocalDate.of(2008, 6, 16))).contains("at least 18 years");
    }

    @Test
    void aPersonWhoTurnedEighteenYesterday_isAccepted() {
        assertThat(problem(LocalDate.of(2008, 6, 14))).isNull();
    }

    @Test
    void aSeventeenYearOld_isRejected() {
        assertThat(problem(LocalDate.of(2009, 6, 15))).contains("at least 18 years");
        assertThat(problem(LocalDate.of(2009, 1, 1))).contains("at least 18 years");
    }

    @Test
    void subtractingOnlyTheYearsWouldBeWrong_theMonthAndDayDecide() {
        // Nacida el 31-12-2008: en junio de 2026 tiene 17 anios aunque 2026 - 2008 = 18.
        assertThat(problem(LocalDate.of(2008, 12, 31))).contains("at least 18 years");
        // Nacida el 1-1-2008: ya cumplio 18.
        assertThat(problem(LocalDate.of(2008, 1, 1))).isNull();
    }

    @Test
    void anAdult_isAccepted() {
        assertThat(problem(LocalDate.of(1990, 5, 20))).isNull();
        assertThat(problem(LocalDate.of(1950, 1, 1))).isNull();
    }

    @Test
    void aFutureDate_isRejected() {
        assertThat(problem(TODAY.plusDays(1))).isEqualTo(AdultBirthDateValidator.FUTURE);
        assertThat(problem(TODAY.plusYears(30))).isEqualTo(AdultBirthDateValidator.FUTURE);
    }

    @Test
    void aDateBefore1900_isRejected() {
        assertThat(problem(LocalDate.of(1899, 12, 31))).isEqualTo(AdultBirthDateValidator.INVALID);
        assertThat(problem(LocalDate.of(1900, 1, 1))).isNull();
    }

    @Test
    void aLeapDayBirthday_isAdultFromMarch1_inNonLeapYears() {
        LocalDate born = LocalDate.of(2008, 2, 29);

        assertThat(AdultBirthDateValidator.problemWith(born, LocalDate.of(2026, 2, 27), 18)).contains("at least 18 years");
        assertThat(AdultBirthDateValidator.problemWith(born, LocalDate.of(2026, 2, 28), 18)).contains("at least 18 years");
        assertThat(AdultBirthDateValidator.problemWith(born, LocalDate.of(2026, 3, 1), 18)).isNull();
        // En un anio bisiesto cumple el 29 de febrero.
        assertThat(AdultBirthDateValidator.problemWith(born, LocalDate.of(2026 + 2, 2, 29), 18)).isNull();
    }

    @Test
    void theMigrationBackfillDate_isAcceptedByTheRule() {
        // La migracion deja a los usuarios existentes con «hoy menos 18 anios»: justo cumplen la regla.
        assertThat(problem(TODAY.minusYears(18))).isNull();
        assertThat(problem(TODAY.minusYears(18).plusDays(1))).isNotNull();
    }

    // ---------- integrada con el DTO del registro ----------

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    private Set<ConstraintViolation<RegisterRequestDTO>> validate(LocalDate birthDate) {
        return validator.validate(RegisterRequestDTO.builder()
                .name("Ana").lastName("Lopez").email("ana@test.com").password("clave12345")
                .birthDate(birthDate).build());
    }

    @Test
    void theRegistrationDto_requiresTheBirthDate() {
        assertThat(validate(null)).extracting(v -> v.getPropertyPath().toString()).containsExactly("birthDate");
        assertThat(validate(null)).extracting(ConstraintViolation::getMessage).containsExactly("Birth date is required");
    }

    @Test
    void theRegistrationDto_acceptsAnAdult_andRejectsAMinorWithAClearMessage() {
        assertThat(validate(LocalDate.now().minusYears(30))).isEmpty();
        assertThat(validate(LocalDate.now().minusYears(18))).isEmpty();

        assertThat(validate(LocalDate.now().minusYears(18).plusDays(1)))
                .extracting(ConstraintViolation::getMessage)
                .containsExactly("You must be at least 18 years old to create an account");
        assertThat(validate(LocalDate.now().plusDays(1)))
                .extracting(ConstraintViolation::getMessage)
                .containsExactly(AdultBirthDateValidator.FUTURE);
    }
}
