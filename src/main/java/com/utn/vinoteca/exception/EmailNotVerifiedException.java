package com.utn.vinoteca.exception;

/**
 * La cuenta existe pero su correo todavia no fue verificado: no puede iniciar
 * sesion. Se responde 403 con el codigo {@link #CODE} para que el cliente
 * ofrezca reenviar el enlace de verificacion.
 */
public class EmailNotVerifiedException extends RuntimeException {

    public static final String CODE = "EMAIL_NOT_VERIFIED";

    public EmailNotVerifiedException() {
        super("Confirmá tu correo electrónico para activar tu cuenta. Podés pedir que te reenviemos el enlace.");
    }
}
