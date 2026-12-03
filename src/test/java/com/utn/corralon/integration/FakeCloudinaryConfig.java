package com.utn.corralon.integration;

import com.utn.corralon.features.imageStorage.FakeImageStorage;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Reemplaza a Cloudinary en las pruebas de integracion: nunca se llama a la nube. */
@TestConfiguration
public class FakeCloudinaryConfig {

    @Bean
    @Primary
    FakeImageStorage fakeCloudinaryStorage() {
        return new FakeImageStorage();
    }
}
