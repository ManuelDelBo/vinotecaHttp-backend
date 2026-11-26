package com.utn.corralon.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

public class PasswordPolicyValidator implements ConstraintValidator<PasswordPolicy, CharSequence> {

    /** true si tiene al menos una letra (Unicode) y al menos un numero (0-9). */
    public static boolean meetsPolicy(CharSequence value) {
        if (value == null) {
            return false;
        }

        boolean letter = false;
        boolean number = false;

        for (int i = 0; i < value.length(); ) {
            int codePoint = Character.codePointAt(value, i);
            letter |= Character.isLetter(codePoint);
            number |= codePoint >= '0' && codePoint <= '9';
            i += Character.charCount(codePoint);
        }

        return letter && number;
    }

    @Override
    public boolean isValid(CharSequence value, ConstraintValidatorContext context) {
        // El valor ausente lo resuelven @NotNull / @NotBlank (y, en la edicion, es opcional).
        return value == null || meetsPolicy(value);
    }
}
