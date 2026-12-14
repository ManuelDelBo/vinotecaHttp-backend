package com.utn.vinoteca.features.imageStorage.config;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import com.utn.vinoteca.features.imageStorage.pending.PendingRetryProperties;
import com.utn.vinoteca.features.imageStorage.storage.CloudinaryImageStorage;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cliente de Cloudinary y su almacenamiento. Cloudinary es el unico almacenamiento de imagenes: si falta alguna de las
 * tres variables obligatorias, la aplicacion NO arranca (no hay alternativa local).
 */
@Configuration
@EnableConfigurationProperties({CloudinaryProperties.class, PendingRetryProperties.class})
public class ImageStorageConfig {

    @Bean
    Cloudinary cloudinary(CloudinaryProperties properties) {
        if (!properties.isConfigured()) {
            throw new MissingCloudinaryCredentialsException(properties.missingVariables());
        }

        return new Cloudinary(ObjectUtils.asMap(
                "cloud_name", properties.cloudName(),
                "api_key", properties.apiKey(),
                "api_secret", properties.apiSecret(),
                "secure", true,
                "timeout", properties.timeoutSeconds()));
    }

    @Bean
    CloudinaryImageStorage cloudinaryImageStorage(Cloudinary cloudinary, CloudinaryProperties properties) {
        return new CloudinaryImageStorage(cloudinary, properties);
    }
}
