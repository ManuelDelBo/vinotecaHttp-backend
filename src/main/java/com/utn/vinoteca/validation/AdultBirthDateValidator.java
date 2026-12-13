package com.utn.vinoteca.validation;

import com.utn.vinoteca.features.user.dto.UserValidationRules;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.time.Clock;
import java.time.LocalDate;

public class AdultBirthDateValidator implements ConstraintValidator<AdultBirthDate, LocalDate> {

    static final String FUTURE = "Birth date cannot be in the future";
    static final String INVALID = "Birth date is not valid";

    private int minAge;

    @Override
    public void initialize(AdultBirthDate constraint) {
        this.minAge = constraint.minAge();
    }

    @Override
    public boolean isValid(LocalDate birthDate, ConstraintValidatorContext context) {
        if (birthDate == null) {
            return true;
        }

        String problem = problemWith(birthDate, LocalDate.now(Clock.systemDefaultZone()), minAge);

        if (problem == null) {
            return true;
        }

        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(problem).addConstraintViolation();
        return false;
    }

    /**
     * Motivo por el que la fecha no sirve, o null si es valida. Recibe «hoy» para poder probar cualquier
     * dia (cumpleanos, 29 de febrero) sin depender del reloj.
     */
    static String problemWith(LocalDate birthDate, LocalDate today, int minAge) {
        if (birthDate.isAfter(today)) {
            return FUTURE;
        }

        if (birthDate.isBefore(UserValidationRules.BIRTH_DATE_MIN)) {
            return INVALID;
        }

        // Mayor de edad si nacio en o antes de «hoy menos 18 anios» (LocalDate.minusYears ajusta el 29-2).
        if (birthDate.isAfter(today.minusYears(minAge))) {
            return "You must be at least " + minAge + " years old to create an account";
        }

        return null;
    }
}
