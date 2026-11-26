package com.utn.corralon.features.emailVerification.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Token de verificacion recibido por correo. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class VerifyEmailRequestDTO {

    @NotBlank(message = "Token is required")
    @Size(max = 200, message = "Token is too long")
    private String token;
}
