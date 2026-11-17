package com.utn.corralon.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * El texto, codificado en UTF-8, no puede superar {@code max} bytes.
 *
 * BCrypt solo admite 72 BYTES, no 72 caracteres: una contrasena con acentos,
 * ene o emojis ocupa mas bytes que caracteres y podria superar el limite sin
 * superar el maximo de caracteres.
 */
@Documented
@Constraint(validatedBy = Utf8MaxBytesValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface Utf8MaxBytes {

    int max();

    String message() default "Must not exceed {max} bytes";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
