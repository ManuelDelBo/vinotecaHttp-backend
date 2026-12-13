package com.utn.vinoteca.features.user.dto;

/**
 * Totales de la pantalla «Gestion de usuarios», calculados en el backend sobre usuarios ACTIVOS.
 *
 * @param administrators   administradores
 * @param employees        empleados
 * @param verifiedCustomers clientes que confirmaron su correo (es el numero de la tarjeta «Clientes»)
 * @param pendingCustomers  clientes sin confirmar con el enlace vigente (NO se suman a los verificados)
 * @param expiredCustomers  clientes sin confirmar con el enlace vencido (NO se suman a los verificados)
 */
public record UserSummaryDTO(
        long administrators,
        long employees,
        long verifiedCustomers,
        long pendingCustomers,
        long expiredCustomers
) {
}
