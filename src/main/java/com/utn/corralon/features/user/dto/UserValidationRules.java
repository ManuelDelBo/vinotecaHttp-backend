package com.utn.corralon.features.user.dto;

/**
 * Limites de los datos de usuario. Unica fuente para registro, alta por
 * administrador y perfil. Deben coincidir con el frontend
 * (src/app/shared/validation/user-rules.ts).
 */
public final class UserValidationRules {

    public static final int NAME_MIN = 2;
    public static final int NAME_MAX = 100;

    public static final int EMAIL_MAX = 255;

    public static final int PASSWORD_MIN = 8;
    // BCrypt solo admite 72 BYTES. El limite en caracteres evita textos
    // enormes; el limite en bytes (UTF-8) es el que realmente importa y es
    // el que se valida con @Utf8MaxBytes.
    public static final int PASSWORD_MAX = 72;
    public static final int PASSWORD_MAX_BYTES = 72;
    // Politica de contrasenas NUEVAS (@PasswordPolicy): al menos una letra y un numero; sin exigir
    // mayusculas ni simbolos. Espejo de passwordPolicyValidators en el frontend.

    // Parte local con letras, digitos, punto y los simbolos habituales; dominio
    // con letras, digitos, punto y guion.
    public static final String EMAIL_REGEX =
            "^[a-zA-Z0-9_!#$%&'*+/=?`{|}~^.-]+@[a-zA-Z0-9.-]+$";

    private UserValidationRules() {
    }
}
