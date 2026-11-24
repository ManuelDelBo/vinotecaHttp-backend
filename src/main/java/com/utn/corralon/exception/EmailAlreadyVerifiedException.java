package com.utn.corralon.exception;

/**
 * El enlace de verificacion pertenece a una cuenta que ya confirmo su correo (por ejemplo, se
 * volvio a abrir el correo despues de confirmar). Se responde 409 con el codigo {@link #CODE}
 * para que el cliente muestre «Tu cuenta ya esta confirmada». No cambia ningun estado ni
 * inicia sesion.
 */
public class EmailAlreadyVerifiedException extends RuntimeException {

    public static final String CODE = "EMAIL_ALREADY_VERIFIED";

    public EmailAlreadyVerifiedException() {
        super("Tu cuenta ya está confirmada.");
    }
}
