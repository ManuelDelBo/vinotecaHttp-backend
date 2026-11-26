package com.utn.corralon.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * La fecha de nacimiento corresponde a una persona de al menos {@code minAge} anios HOY (18 por defecto):
 *
 * - no puede ser futura,
 * - no puede ser anterior al 1-1-1900,
 * - tiene que ser de una persona mayor de edad: se compara la fecha completa (dia y mes), no solo los
 *   anios. Cumple 18 el dia de su cumpleanos; quien nacio un 29 de febrero es mayor de edad desde el 1
 *   de marzo en los anios no bisiestos (la fecha debe ser anterior o igual a «hoy menos 18 anios»).
 *
 * Espejo de {@code birthDateValidator} en el frontend (src/app/shared/validation/user-rules.ts). El valor
 * ausente lo resuelve {@code @NotNull}.
 */
@Documented
@Constraint(validatedBy = AdultBirthDateValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface AdultBirthDate {

    int minAge() default 18;

    String message() default "You must be at least 18 years old to create an account";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
