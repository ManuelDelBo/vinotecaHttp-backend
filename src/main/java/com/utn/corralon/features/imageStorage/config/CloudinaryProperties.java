package com.utn.corralon.features.imageStorage.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Credenciales y carpeta de Cloudinary (prefijo app.cloudinary, variables CLOUDINARY_*). Solo viven en el backend: ni
 * se envian a Angular ni se escriben en logs ({@link #toString()} no las muestra).
 *
 * @param cloudName      nombre de la cuenta
 * @param apiKey         clave de la API
 * @param apiSecret      secreto de la API
 * @param folder         carpeta raiz de los recursos (CLOUDINARY_FOLDER, por ejemplo vinoteca-dev)
 * @param timeoutSeconds tiempo maximo de cada llamada a Cloudinary
 */
@ConfigurationProperties(prefix = "app.cloudinary")
public record CloudinaryProperties(String cloudName, String apiKey, String apiSecret, String folder, Integer timeoutSeconds) {

    public CloudinaryProperties {
        cloudName = cloudName == null ? "" : cloudName.trim();
        apiKey = apiKey == null ? "" : apiKey.trim();
        apiSecret = apiSecret == null ? "" : apiSecret.trim();
        folder = normalizeFolder(folder);
        timeoutSeconds = timeoutSeconds == null || timeoutSeconds <= 0 ? 30 : timeoutSeconds;
    }

    /** Las tres variables obligatorias estan definidas y no vacias. */
    public boolean isConfigured() {
        return !cloudName.isEmpty() && !apiKey.isEmpty() && !apiSecret.isEmpty();
    }

    /** Nombres de las variables obligatorias que estan sin definir o vacias. */
    public List<String> missingVariables() {
        List<String> missing = new ArrayList<>();

        if (cloudName.isEmpty()) {
            missing.add("CLOUDINARY_CLOUD_NAME");
        }
        if (apiKey.isEmpty()) {
            missing.add("CLOUDINARY_API_KEY");
        }
        if (apiSecret.isEmpty()) {
            missing.add("CLOUDINARY_API_SECRET");
        }

        return missing;
    }

    private static String normalizeFolder(String value) {
        String folder = value == null ? "" : value.trim().replaceAll("^/+|/+$", "");
        return folder.isEmpty() ? "vinoteca" : folder;
    }

    @Override
    public String toString() {
        return "CloudinaryProperties[cloudName=" + cloudName + ", apiKey=***, apiSecret=***, folder=" + folder
                + ", timeoutSeconds=" + timeoutSeconds + "]";
    }
}
