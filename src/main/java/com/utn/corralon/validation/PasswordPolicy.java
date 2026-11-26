package com.utn.corralon.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Politica de las contrasenas NUEVAS: al menos una letra y al menos un numero. El largo minimo (8) y el
 * maximo (72 caracteres y 72 bytes) los validan {@code @Size} y {@link Utf8MaxBytes}. No exige mayusculas
 * ni simbolos.
 *
 * Es el espejo de {@code passwordPolicyValidators} en el frontend
 * (src/app/shared/validation/user-rules.ts): letra = cualquier letra Unicode (\p{L}), numero = 0-9.
 * No se aplica al login: las cuentas existentes siguen ingresando con la contrasena que tenian.
 */
@Documented
@Constraint(validatedBy = PasswordPolicyValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface PasswordPolicy {

    String message() default "Password must contain at least one letter and one number";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
