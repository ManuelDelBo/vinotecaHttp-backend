package com.utn.vinoteca.features.user.dto;

/**
 * Estado de la verificacion del correo de una cuenta, para la gestion de usuarios.
 *
 * - VERIFIED: confirmo su correo.
 * - PENDING: se registro, todavia no confirmo y el enlace sigue vigente (24 horas).
 * - LINK_EXPIRED: el enlace vencio, pero la cuenta existe y puede pedir otro hasta los 7 dias.
 */
public enum VerificationStatus {
    VERIFIED,
    PENDING,
    LINK_EXPIRED
}
