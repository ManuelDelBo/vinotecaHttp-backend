package com.utn.vinoteca.features.auth;

import jakarta.validation.constraints.NotBlank;

// El login solo exige que los campos no esten vacios: no valida formato ni
// longitud para no dejar afuera a cuentas creadas con reglas anteriores.
public record AuthRequest(
        @NotBlank(message = "Username is required")
        String username,
        @NotBlank(message = "Password is required")
        String password
) {
}
