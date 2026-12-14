package com.utn.vinoteca.integration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.actuate.endpoint.HealthEndpointGroups;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** El estado que usa Docker es publico y no cuenta nada; el resto de Actuator esta cerrado. */
class HealthEndpointIntegrationTest extends AbstractHttpIntegrationTest {

    private static final String READINESS = "/actuator/health/readiness";

    private static final String[] CLOSED = {
            "/actuator", "/actuator/health", "/actuator/health/liveness", "/actuator/health/db",
            "/actuator/env", "/actuator/metrics", "/actuator/beans", "/actuator/configprops"
    };

    @Autowired
    private HealthEndpointGroups groups;

    @Test
    void readiness_isPublic_andShowsOnlyTheStatus() throws Exception {
        mockMvc.perform(get(READINESS))
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"UP\"}", org.springframework.test.json.JsonCompareMode.STRICT));
    }

    @Test
    void readiness_dependsOnTheDatabase_andNotOnTheMailServer() {
        assertThat(groups.get("readiness").isMember("db")).isTrue();
        assertThat(groups.get("readiness").isMember("readinessState")).isTrue();
        assertThat(groups.get("readiness").isMember("mail")).isFalse();
    }

    @Test
    void theRestOfActuator_isClosed_evenForAnAdministrator() throws Exception {
        String admin = adminToken();
        for (String path : CLOSED) {
            mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
            mockMvc.perform(authorized(get(path), admin)).andExpect(status().isForbidden());
        }
        mockMvc.perform(post(READINESS)).andExpect(status().isUnauthorized());
    }

    private MockHttpServletRequestBuilder authorized(MockHttpServletRequestBuilder request, String token) {
        return request.header(HttpHeaders.AUTHORIZATION, bearer(token));
    }
}
