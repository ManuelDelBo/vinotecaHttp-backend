package com.utn.vinoteca.integration;

import com.utn.vinoteca.features.auth.CredentialsRepository;
import com.utn.vinoteca.features.auth.PasswordResetTokenService;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Con {@code app.password-recovery.enabled=false} el pedido no envia ningun correo (ni el de
 * recuperacion ni el de verificacion), responde igual que siempre, y los enlaces ya emitidos no sirven.
 */
@TestPropertySource(properties = "app.password-recovery.enabled=false")
class PasswordRecoveryDisabledIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private CredentialsRepository credentialsRepository;

    @Autowired
    private PasswordResetTokenService resetTokens;

    @Test
    void thePasswordRecoveryStatus_saysItIsDisabled() throws Exception {
        mockMvc.perform(get("/api/auth/password-recovery"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));
    }

    @Test
    void noEmailIsSent_forAnyKindOfAccount_andTheAnswerIsTheSame() throws Exception {
        String verified = "off-" + shortId() + "@test.com";
        registerCustomer(verified);
        String pending = "off-" + shortId() + "@test.com";
        registerPendingCustomer(pending);
        clearInvocations(emailService);

        List<String> bodies = List.of(
                forgot(verified, "198.18.0.1").andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                forgot(pending, "198.18.0.2").andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                forgot("off-" + shortId() + "@test.com", "198.18.0.3")
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(bodies).allMatch(body -> body.equals(bodies.get(0))).allMatch(body -> !body.isBlank());
        // Ni recuperacion ni verificacion: la funcion esta apagada.
        verifyNoInteractions(emailService);
    }

    @Test
    void aLinkIssuedBeforeDisablingItDoesNotWork() throws Exception {
        String email = "off-" + shortId() + "@test.com";
        registerCustomer(email);
        String hash = credentialsRepository.findByUsername(email).orElseThrow().getPassword();
        String token = resetTokens.issue(email, hash);

        mockMvc.perform(post("/api/auth/reset-password")
                        .with(request -> {
                            request.setRemoteAddr("198.18.0.4");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"" + token + "\", \"newPassword\": \"nueva-clave-segura-7\"}"))
                .andExpect(status().isBadRequest());

        login(email, PASSWORD);
    }

    private ResultActions forgot(String email, String address) throws Exception {
        return mockMvc.perform(post("/api/auth/forgot-password")
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"" + email + "\"}"));
    }
}
