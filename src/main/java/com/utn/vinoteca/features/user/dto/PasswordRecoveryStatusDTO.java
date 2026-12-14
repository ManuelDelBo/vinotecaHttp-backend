package com.utn.vinoteca.features.user.dto;

/** Si la recuperacion de contrasena esta habilitada en este servidor (la consulta el frontend). */
public record PasswordRecoveryStatusDTO(boolean enabled) {
}
