package com.utn.corralon.integration;

import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.geocoding.provider.GeocodedPlace;
import com.utn.corralon.features.geocoding.provider.GeocodingProvider;
import com.utn.corralon.features.geocoding.provider.GeocodingUnavailableException;
import com.utn.corralon.features.geocoding.provider.GeocodingUnavailableException.Reason;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Endpoints de geocodificacion por HTTP con el proveedor SIMULADO: permisos, validacion, formato y errores. */
// Las pruebas van mas rapido que el tope de 5 llamadas por segundo (ese tope se prueba en GeocodingServiceTest).
@TestPropertySource(properties = "app.geocoding.requests-per-second=1000")
class GeocodingEndpointIntegrationTest extends AbstractHttpIntegrationTest {

    @MockitoBean
    private GeocodingProvider provider;

    @BeforeEach
    void stub() {
        when(provider.attribution()).thenReturn("Powered by prueba");
        when(provider.search(anyString(), anyInt())).thenReturn(List.of(new GeocodedPlace("Colón 1000, Mar del Plata",
                "Colón", "1000", "Mar del Plata", "Buenos Aires", "B7600", "AR",
                new BigDecimal("-38.011045"), new BigDecimal("-57.535133"), "building")));
        when(provider.reverse(any(), any())).thenReturn(List.of());
    }

    private ResultActions search(String token, String query) throws Exception {
        var request = get("/api/geocoding/search").param("q", query);
        return mockMvc.perform(token == null ? request : request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    private ResultActions reverse(String token, String lat, String lon) throws Exception {
        var request = get("/api/geocoding/reverse").param("lat", lat).param("lon", lon);
        return mockMvc.perform(token == null ? request : request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    @Test
    void anonymousVisitorsAndStaffWithoutAddressPermissionsAreRejected() throws Exception {
        search(null, "colon").andExpect(status().isUnauthorized());
        reverse(null, "-38", "-57").andExpect(status().isUnauthorized());

        String email = "empleado-" + shortId() + "@test.com";
        userService.create(UserRequestDTO.builder().email(email).name("Staff").lastName("Test")
                .password(PASSWORD).role(Roles.ROLE_EMPLOYEE).birthDate(LocalDate.of(1990, 1, 1)).build());
        String employee = login(email, PASSWORD);
        search(employee, "colon").andExpect(status().isForbidden());
        reverse(employee, "-38", "-57").andExpect(status().isForbidden());

        verify(provider, never()).search(anyString(), anyInt());
        verify(provider, never()).reverse(any(), any());
    }

    @Test
    void customersAndAdminsGetNormalizedResults_thatAreNotCachedByClients() throws Exception {
        for (String token : new String[]{registerCustomer(), adminToken()}) {
            search(token, "colon 1000 " + shortId())
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                    .andExpect(jsonPath("$.attribution").value("Powered by prueba"))
                    .andExpect(jsonPath("$.results[0].street").value("Colón"))
                    .andExpect(jsonPath("$.results[0].streetNumber").value("1000"))
                    .andExpect(jsonPath("$.results[0].province").value("Buenos Aires"))
                    .andExpect(jsonPath("$.results[0].zipCode").value("B7600"))
                    .andExpect(jsonPath("$.results[0].countryCode").value("AR"))
                    .andExpect(jsonPath("$.results[0].latitude").value(-38.011045))
                    .andExpect(jsonPath("$.results[0].longitude").value(-57.535133));
            reverse(token, "-38.0055", "-57.5426").andExpect(status().isOk()).andExpect(jsonPath("$.results").isEmpty());
        }
    }

    private ResultActions autocomplete(String token, String query) throws Exception {
        var request = get("/api/geocoding/autocomplete").param("q", query);
        return mockMvc.perform(token == null ? request : request.header(HttpHeaders.AUTHORIZATION, bearer(token)));
    }

    @Test
    void autocompleteHasTheSamePermissionsFormatAndErrors() throws Exception {
        autocomplete(null, "colon").andExpect(status().isUnauthorized());
        verify(provider, never()).autocomplete(any());

        String customer = registerCustomer();
        autocomplete(customer, "ab").andExpect(status().isBadRequest());

        when(provider.autocomplete(any())).thenReturn(List.of(new GeocodedPlace("Avenida Colón, Mar del Plata",
                "Avenida Colón", null, "Mar del Plata", "Buenos Aires", null, "AR",
                new BigDecimal("-38.011045"), new BigDecimal("-57.535133"), "street")));
        autocomplete(customer, "colo " + shortId())
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.attribution").value("Powered by prueba"))
                .andExpect(jsonPath("$.results[0].street").value("Avenida Colón"))
                .andExpect(jsonPath("$.results[0].precision").value("street"));

        when(provider.autocomplete(any())).thenReturn(List.of());
        autocomplete(customer, "nada " + shortId()).andExpect(status().isOk()).andExpect(jsonPath("$.results").isEmpty());

        doThrow(new GeocodingUnavailableException(Reason.TIMEOUT)).when(provider).autocomplete(any());
        autocomplete(customer, "lento " + shortId())
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.code").value("GEOCODING_TIMEOUT"));
    }

    @Test
    void invalidParametersAreBadRequests() throws Exception {
        String customer = registerCustomer();
        String auth = bearer(customer);

        search(customer, "ab").andExpect(status().isBadRequest());
        search(customer, "x".repeat(201)).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/geocoding/search").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/geocoding/search").param("q", "colon").param("limit", "50")
                .header(HttpHeaders.AUTHORIZATION, auth)).andExpect(status().isBadRequest());
        reverse(customer, "91", "0").andExpect(status().isBadRequest());
        reverse(customer, "0", "181").andExpect(status().isBadRequest());
        reverse(customer, "norte", "0").andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/geocoding/reverse").param("lat", "1").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isBadRequest());

        verify(provider, never()).search(anyString(), anyInt());
        verify(provider, never()).reverse(any(), any());
    }

    @Test
    // La ultima falla deja al servicio en pausa (limite del proveedor): no debe heredarla otra prueba.
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
    void providerFailuresHaveAClearCode_andManualAddressesKeepWorking() throws Exception {
        String customer = registerCustomer();
        Object[][] cases = {
                {Reason.NOT_CONFIGURED, 503}, {Reason.REJECTED_KEY, 503}, {Reason.TIMEOUT, 504},
                {Reason.CONNECTION, 502}, {Reason.BAD_RESPONSE, 502}, {Reason.QUOTA_EXCEEDED, 429}};

        for (Object[] expected : cases) {
            Reason reason = (Reason) expected[0];
            doThrow(new GeocodingUnavailableException(reason)).when(provider).reverse(any(), any());
            // Un punto distinto cada vez: las respuestas buenas quedan en memoria.
            reverse(customer, "-30." + (reason.ordinal() + 1), "-60.5")
                    .andExpect(status().is((int) expected[1]))
                    .andExpect(jsonPath("$.code").value("GEOCODING_" + reason.name()))
                    .andExpect(jsonPath("$.message").isNotEmpty());
        }

        mockMvc.perform(post("/api/addresses").header(HttpHeaders.AUTHORIZATION, bearer(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"street\": \"Colón\", \"streetNumber\": \"1\", \"city\": \"Mar del Plata\", \"zipCode\": \"7600\", "
                                + "\"countryCode\": \"AR\", \"latitude\": -38.0055, \"longitude\": -57.5426, \"locationConfirmed\": true}"))
                .andExpect(status().isCreated());
    }

    @Test
    void tooManyRequestsFromOneUserAreLimited() throws Exception {
        String customer = registerCustomer();

        for (int i = 0; i < 30; i++) {
            search(customer, "consulta repetida").andExpect(status().isOk());
        }

        search(customer, "consulta repetida")
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }
}
