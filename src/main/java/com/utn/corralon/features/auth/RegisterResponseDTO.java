package com.utn.corralon.features.auth;

import com.utn.corralon.features.user.dto.UserResponseDTO;

import java.util.List;
import java.util.UUID;

/**
 * Respuesta del registro publico: los mismos datos de usuario que antes mas
 * el token de sesion, para que el cliente quede autenticado sin tener que
 * iniciar sesion aparte.
 */
public record RegisterResponseDTO(
        UUID externalId,
        String email,
        String name,
        String lastName,
        List<Roles> roles,
        Boolean active,
        String token
) {

    public static RegisterResponseDTO of(UserResponseDTO user, String token) {
        return new RegisterResponseDTO(
                user.getExternalId(),
                user.getEmail(),
                user.getName(),
                user.getLastName(),
                user.getRoles(),
                user.getActive(),
                token
        );
    }
}
