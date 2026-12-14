package com.utn.vinoteca.features.auth;

import com.utn.vinoteca.features.user.dto.UserResponseDTO;

import java.util.List;
import java.util.UUID;

/**
 * Respuesta del registro publico. La cuenta queda PENDIENTE de verificacion: no
 * se entrega ningun token ni se inicia sesion. El cliente debe pedirle al usuario
 * que confirme su correo con el enlace que se le envio.
 */
public record RegisterResponseDTO(
        UUID externalId,
        String email,
        String name,
        String lastName,
        List<Roles> roles,
        Boolean active,
        boolean emailVerificationRequired
) {
    public static RegisterResponseDTO of(UserResponseDTO user) {
        return new RegisterResponseDTO(
                user.getExternalId(),
                user.getEmail(),
                user.getName(),
                user.getLastName(),
                user.getRoles(),
                user.getActive(),
                true
        );
    }
}
