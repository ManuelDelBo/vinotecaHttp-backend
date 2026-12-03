package com.utn.corralon.features.imageStorage.config;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Muestra el problema como un aviso claro de arranque, sin la traza (registrado en META-INF/spring.factories). */
public class MissingCloudinaryCredentialsFailureAnalyzer
        extends AbstractFailureAnalyzer<MissingCloudinaryCredentialsException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, MissingCloudinaryCredentialsException cause) {
        return new FailureAnalysis(cause.getMessage(),
                "Definir CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY y CLOUDINARY_API_SECRET en el archivo .env o en las "
                        + "variables de entorno (Cloudinary > Dashboard > API Keys). Ver docs/imagenes-cloudinary.md.",
                cause);
    }
}
