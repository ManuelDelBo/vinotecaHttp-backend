package com.utn.vinoteca.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Limites del registro y del reenvio publicos contra el envio masivo de correos de verificacion
 * a terceros. El resto de las suites sube estos topes; aqui se usan valores chicos.
 */
@TestPropertySource(properties = {
        "app.email-verification.max-registrations-per-ip-per-hour=3",
        "app.email-verification.max-resends-per-ip-per-hour=2"
})
class RegistrationRateLimitIntegrationTest extends AbstractHttpIntegrationTest {

    @Test
    void registrationsFromOneIp_areCappedAcrossDifferentEmails_andNoMoreMailGoesOut() throws Exception {
        String address = "203.0.113.10";
        String[] emails = {newEmail(), newEmail(), newEmail(), newEmail()};

        for (int i = 0; i < 3; i++) {
            register(emails[i], address).andExpect(status().isCreated());
        }

        register(emails[3], address)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));

        // El pedido rechazado no crea la cuenta ni envia correo.
        verify(emailService, times(3)).sendEmailVerificationEmail(any(), any(), any());
        verify(emailService, never()).sendEmailVerificationEmail(eq(emails[3]), any(), any());

        // Otra IP no se ve afectada.
        register(emails[3], "203.0.113.11").andExpect(status().isCreated());
    }

    @Test
    void registrationsOfOneEmail_areCappedAtFivePerHour_evenFromDifferentIps() throws Exception {
        String victim = newEmail();

        for (int i = 0; i < 5; i++) {
            register(victim, "198.51.100." + (20 + i)).andExpect(status().isCreated());
        }

        register(victim, "198.51.100.99").andExpect(status().isTooManyRequests());
    }

    @Test
    void theRateLimitAnswer_isTheSameWhetherTheEmailIsRegisteredOrNot() throws Exception {
        String address = "192.0.2.50";
        String verified = registerVerifiedAccount();
        String unknown = newEmail();

        for (int i = 0; i < 3; i++) {
            register(newEmail(), address).andExpect(status().isCreated());
        }

        String forVerified = register(verified, address)
                .andExpect(status().isTooManyRequests()).andReturn().getResponse().getContentAsString();
        String forUnknown = register(unknown, address)
                .andExpect(status().isTooManyRequests()).andReturn().getResponse().getContentAsString();

        // El mensaje del limite sale del cliente, no de la cuenta: el 429 no filtra nada.
        org.assertj.core.api.Assertions.assertThat(forVerified).isEqualTo(forUnknown);
    }

    @Test
    void resendsFromOneIp_areCappedAcrossDifferentEmails_withTheSameAnswerForAnyEmail() throws Exception {
        String address = "192.0.2.77";
        String pending = newEmail();
        registerPendingCustomer(pending);

        resend(pending, address).andExpect(status().isOk());
        resend(newEmail(), address).andExpect(status().isOk());

        // Tercer pedido desde la IP: 429 aunque el correo sea otro y no exista.
        resend(newEmail(), address)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        resend(pending, address).andExpect(status().isTooManyRequests());

        // Otra IP sigue pudiendo reenviar (con respuesta uniforme).
        resend(newEmail(), "192.0.2.78")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isString());
    }

    // ------------------------------------------------------------------ helpers

    private String registerVerifiedAccount() throws Exception {
        String email = newEmail();
        registerCustomer(email);
        return email;
    }

    private ResultActions register(String email, String address) throws Exception {
        return mockMvc.perform(post("/api/auth/register")
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"name": "Ana", "lastName": "Lopez", "email": "%s", "password": "%s", "birthDate": "1990-05-20"}
                        """.formatted(email, PASSWORD)));
    }

    private ResultActions resend(String email, String address) throws Exception {
        return mockMvc.perform(post("/api/auth/resend-verification")
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"" + email + "\"}"));
    }

    private static String newEmail() {
        return "limite-" + UUID.randomUUID().toString().substring(0, 8) + "@test.com";
    }
}
