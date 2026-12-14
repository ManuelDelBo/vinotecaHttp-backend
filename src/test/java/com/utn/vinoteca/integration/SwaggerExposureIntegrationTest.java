package com.utn.vinoteca.integration;

import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sin perfil (desarrollo local) la documentacion de la API esta disponible. En
 * produccion (perfil "prod") se desactiva: ver ProductionProfileConfigTest.
 */
class SwaggerExposureIntegrationTest extends AbstractHttpIntegrationTest {

    @Test
    void inLocalDevelopment_theOpenApiDocumentIsAvailable() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists());
    }
}
