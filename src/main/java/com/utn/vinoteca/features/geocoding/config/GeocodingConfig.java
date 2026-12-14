package com.utn.vinoteca.features.geocoding.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Slf4j
@Configuration
@EnableConfigurationProperties(GeocodingProperties.class)
public class GeocodingConfig {

    public GeocodingConfig(GeocodingProperties properties) {
        if (!properties.hasApiKey()) {
            log.warn("Geocodificacion NO configurada: definir GEOAPIFY_API_KEY en el .env o en las variables de entorno. "
                    + "El resto de la aplicacion funciona; las direcciones se cargan a mano.");
        }
    }
}
