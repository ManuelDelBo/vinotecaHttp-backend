package com.utn.vinoteca.features.emailVerification.dto;

import com.utn.vinoteca.features.user.dto.UserValidationRules;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Pedido de reenvio del enlace de verificacion. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class ResendVerificationRequestDTO {

    @NotBlank(message = "Email is required")
    @Email(message = "Email is not valid", regexp = UserValidationRules.EMAIL_REGEX)
    @Size(max = UserValidationRules.EMAIL_MAX, message = "Email must have at most 255 characters")
    private String email;
}
