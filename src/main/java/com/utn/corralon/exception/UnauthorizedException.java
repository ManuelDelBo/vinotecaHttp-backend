package com.utn.corralon.exception;

/**
 * La persona esta autenticada pero no puede operar sobre ese recurso (un pedido, pago, direccion o aviso ajeno).
 * Por eso responde 403 y no 401: el 401 significa "sesion invalida o vencida" y hace que Angular cierre la sesion
 * (auth-interceptor). La falta de sesion o un token vencido los resuelve Spring Security (RestAuthenticationEntryPoint
 * y JwtAuthenticationFilter), no esta excepcion.
 */
public class UnauthorizedException extends RuntimeException {
    public UnauthorizedException(String message) {
        super(message);
    }
}
