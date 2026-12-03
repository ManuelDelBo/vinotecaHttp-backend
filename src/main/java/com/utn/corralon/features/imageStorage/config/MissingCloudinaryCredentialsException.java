package com.utn.corralon.features.imageStorage.config;

import java.util.List;

/** Falta configuracion obligatoria de Cloudinary. El mensaje nombra las variables, nunca sus valores. */
public class MissingCloudinaryCredentialsException extends IllegalStateException {

    public MissingCloudinaryCredentialsException(List<String> missing) {
        super("Faltan las credenciales de Cloudinary (" + String.join(", ", missing)
                + "). Cloudinary es el unico almacenamiento de imagenes: la aplicacion no arranca sin ellas.");
    }
}
