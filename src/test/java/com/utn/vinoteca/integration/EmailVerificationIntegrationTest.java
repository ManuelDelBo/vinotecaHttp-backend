package com.utn.vinoteca.integration;

import com.utn.vinoteca.config.AppTime;
import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.emailVerification.entity.EmailVerificationTokenEntity;
import com.utn.vinoteca.features.emailVerification.repository.EmailVerificationTokenRepository;
import com.utn.vinoteca.features.user.dto.UserRequestDTO;
import com.utn.vinoteca.features.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verificacion de correo: la cuenta queda pendiente (sin sesion ni token) hasta confirmar
 * el correo; confirmarlo la activa e inicia la sesion.
 */
class EmailVerificationIntegrationTest extends AbstractHttpIntegrationTest {

    private static final AtomicInteger ADDRESSES = new AtomicInteger();

    @Autowired
    private EmailVerificationTokenRepository tokenRepository;

    // ------------------------------------------------------------- registro y login

    @Test
    void registration_createsAPendingAccount_withoutSessionAndWithASingleEmail() throws Exception {
        String email = newEmail();

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson(email, PASSWORD, "Ana")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.emailVerificationRequired").value(true))
                .andExpect(jsonPath("$.token").doesNotExist());

        assertThat(userOf(email).getEmailVerifiedAt()).isNull();

        // Un unico correo: la verificacion hace de bienvenida.
        verify(emailService, times(1)).sendEmailVerificationEmail(eq(email), eq("Ana"), any());
        verify(emailService, never()).sendWelcomeEmail(any(), any());
    }

    @Test
    void aPendingAccount_cannotLogIn_andIsTold() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"))
                .andExpect(jsonPath("$.message").value(containsString("Confirmá tu correo")))
                .andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void theNotVerifiedMessage_isOnlyGivenWithTheRightPassword() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);

        // Contrasena incorrecta o cuenta inexistente: el mismo 401 de siempre, sin pistas.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, "otra-clave-9")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(newEmail(), PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------- verificar

    @Test
    void verifying_activatesTheAccount_andStartsTheSession() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);

        String body = verifyToken(lastVerificationToken(email), ip())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String sessionToken = JsonPath.read(body, "$.token");

        assertThat(userOf(email).getEmailVerifiedAt()).isNotNull();

        // El token de sesion funciona y la cuenta ya puede iniciar sesion normalmente.
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(sessionToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.emailVerified").value(true));
        login(email, PASSWORD);
    }

    @Test
    void theTokenIsStoredHashed_neverInPlainText() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String raw = lastVerificationToken(email);

        List<EmailVerificationTokenEntity> stored = tokensOf(email);

        assertThat(stored).hasSize(1);
        assertThat(stored.get(0).getTokenHash()).hasSize(64).isNotEqualTo(raw).doesNotContain(raw);
        assertThat(stored.get(0).getEmail()).isEqualTo(email);
        assertThat(stored.get(0).getExpiresAt()).isAfter(AppTime.now().plusHours(23));
        assertThat(stored.get(0).getExpiresAt()).isBefore(AppTime.now().plusHours(25));
    }

    @Test
    void aTokenWorksOnce_andInvalidLinksAllGetTheSameAnswer() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String token = lastVerificationToken(email);

        verifyToken(token, ip()).andExpect(status().isOk());

        String expected = "El enlace no es válido o ya venció. Pedí uno nuevo.";

        // Ya usado y la cuenta ya esta confirmada: aviso claro (409), no el error generico.
        verifyToken(token, ip())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_VERIFIED"));
        // Inexistente, alterado y vacio.
        verifyToken("no-existe-" + shortId(), ip()).andExpect(status().isBadRequest()).andExpect(content().string(expected));
        verifyToken(token.substring(0, token.length() - 1) + "x", ip()).andExpect(status().isBadRequest());
        verifyToken("", ip()).andExpect(status().isBadRequest());
    }

    @Test
    void anExpiredToken_isRejected() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String token = lastVerificationToken(email);

        transaction().executeWithoutResult(status -> tokensOf(email).forEach(t -> {
            t.setExpiresAt(AppTime.now().minusMinutes(1));
            tokenRepository.save(t);
        }));

        verifyToken(token, ip()).andExpect(status().isBadRequest());
        assertThat(userOf(email).getEmailVerifiedAt()).isNull();
    }

    // ------------------------------------------------------------- bienvenida y enlace ya usado

    @Test
    void theWelcomeEmail_isSentWhenTheAccountIsConfirmed_notWhenRegistering_andOnlyOnce() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);

        // Registrarse solo envia la confirmacion.
        verify(emailService, never()).sendWelcomeEmail(any(), any());

        String token = lastVerificationToken(email);
        verifyToken(token, ip()).andExpect(status().isOk());

        verify(emailService, times(1)).sendWelcomeEmail(email, "Ana");

        // Volver a usar el mismo enlace no envia otra bienvenida.
        verifyToken(token, ip()).andExpect(status().isConflict());
        verify(emailService, times(1)).sendWelcomeEmail(eq(email), any());
    }

    @Test
    void noWelcomeEmail_isSentWhenTheLinkIsRejected() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);

        verifyToken("no-existe-" + shortId(), ip()).andExpect(status().isBadRequest());

        verify(emailService, never()).sendWelcomeEmail(any(), any());
    }

    @Test
    void reopeningTheLinkOfAConfirmedAccount_says_itIsAlreadyConfirmed_withoutChangingAnything() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String token = lastVerificationToken(email);
        verifyToken(token, ip()).andExpect(status().isOk());

        LocalDateTime verifiedAt = userOf(email).getEmailVerifiedAt();
        int tokensBefore = tokensOf(email).size();

        verifyToken(token, ip())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_VERIFIED"))
                .andExpect(jsonPath("$.message").value("Tu cuenta ya está confirmada."))
                // No inicia sesion ni devuelve nada sobre la cuenta.
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.email").doesNotExist());

        assertThat(userOf(email).getEmailVerifiedAt()).isEqualTo(verifiedAt);
        assertThat(tokensOf(email)).hasSize(tokensBefore);
    }

    @Test
    void anExpiredLinkOfAConfirmedAccount_alsoSaysItIsAlreadyConfirmed() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String token = lastVerificationToken(email);
        verifyToken(token, ip()).andExpect(status().isOk());

        transaction().executeWithoutResult(status -> tokensOf(email).forEach(t -> {
            t.setExpiresAt(AppTime.now().minusMinutes(1));
            tokenRepository.save(t);
        }));

        verifyToken(token, ip()).andExpect(status().isConflict());
    }

    @Test
    void anOldLinkReplacedByANewerOne_ofAnAccountStillPending_isStillGenericallyInvalid() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String oldToken = lastVerificationToken(email);

        // Reenviar invalida el enlace anterior.
        resend(email, ip()).andExpect(status().isOk());

        // La cuenta NO esta confirmada: no se da ninguna pista, es el mismo error generico.
        verifyToken(oldToken, ip())
                .andExpect(status().isBadRequest())
                .andExpect(content().string("El enlace no es válido o ya venció. Pedí uno nuevo."));
        assertThat(userOf(email).getEmailVerifiedAt()).isNull();
    }

    @Test
    void aLinkOfADisabledAccount_neverSaysItIsConfirmed() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String token = lastVerificationToken(email);
        verifyToken(token, ip()).andExpect(status().isOk());

        mockMvc.perform(delete("/api/users/{id}", userOf(email).getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken())))
                .andExpect(status().isNoContent());

        // Cuenta deshabilitada: mismo error generico, sin revelar su estado.
        verifyToken(token, ip()).andExpect(status().isBadRequest());
    }

    @Test
    void twoSimultaneousVerificationsOfTheSameToken_onlyOneWins() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String token = lastVerificationToken(email);

        List<Integer> statuses = runAtTheSameTime(List.of(
                () -> verifyToken(token, ip()).andReturn().getResponse().getStatus(),
                () -> verifyToken(token, ip()).andReturn().getResponse().getStatus()));

        // Solo una gana; la otra pierde el UPDATE atomico (400) o ya ve la cuenta confirmada (409).
        assertThat(statuses).filteredOn(status -> status == 200).hasSize(1);
        assertThat(statuses).filteredOn(status -> status != 200).hasSize(1).allMatch(status -> status == 400 || status == 409);
        // Y nunca se activa dos veces ni se manda mas de una bienvenida.
        verify(emailService, times(1)).sendWelcomeEmail(eq(email), any());
    }

    @Test
    void aTokenCannotVerifyAnotherUsersAddress() throws Exception {
        String first = newEmail();
        String second = newEmail();
        registerPendingCustomer(first);
        registerPendingCustomer(second);

        // El token de la primera cuenta solo verifica a la primera: no recibe ninguna direccion.
        verifyToken(lastVerificationToken(first), ip()).andExpect(status().isOk());

        assertThat(userOf(first).getEmailVerifiedAt()).isNotNull();
        assertThat(userOf(second).getEmailVerifiedAt()).isNull();
    }

    @Test
    void aDisabledAccount_cannotBeActivated() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String token = lastVerificationToken(email);

        mockMvc.perform(delete("/api/users/{id}", userOf(email).getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken())))
                .andExpect(status().isNoContent());

        verifyToken(token, ip()).andExpect(status().isBadRequest());
    }

    @Test
    void tooManyVerificationAttemptsFromOneAddress_getAn429() throws Exception {
        String address = ip();

        for (int attempt = 0; attempt < 10; attempt++) {
            verifyToken("intento-" + attempt, address).andExpect(status().isBadRequest());
        }

        verifyToken("intento-11", address)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        // Otra direccion no se ve afectada.
        verifyToken("intento-12", ip()).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------- reenvio

    @Test
    void resend_givesTheSameAnswerForAnyEmail_andOnlySendsToPendingAccounts() throws Exception {
        String pending = newEmail();
        String verified = newEmail();
        registerPendingCustomer(pending);
        registerCustomer(verified);
        clearInvocations(emailService);

        String forPending = resend(pending, ip()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String forVerified = resend(verified, ip()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String forUnknown = resend(newEmail(), ip()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(forPending).isEqualTo(forVerified).isEqualTo(forUnknown).isNotBlank();
        verify(emailService, times(1)).sendEmailVerificationEmail(any(), any(), any());
        verify(emailService).sendEmailVerificationEmail(eq(pending), any(), any());
    }

    @Test
    void aNewLinkInvalidatesTheOldOne() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String oldToken = lastVerificationToken(email);

        resend(email, ip()).andExpect(status().isOk());
        String newToken = lastVerificationToken(email);

        assertThat(newToken).isNotEqualTo(oldToken);
        verifyToken(oldToken, ip()).andExpect(status().isBadRequest());
        verifyToken(newToken, ip()).andExpect(status().isOk());
    }

    @Test
    void resend_waitsSixtySecondsBetweenRequests_forAnyEmail() throws Exception {
        String email = newEmail();
        String address = ip();
        registerPendingCustomer(email);

        resend(email, address).andExpect(status().isOk());
        resend(email, address)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        // Igual con un correo que no existe: el limite no delata que cuentas hay.
        String unknown = newEmail();
        resend(unknown, address).andExpect(status().isOk());
        resend(unknown, address).andExpect(status().isTooManyRequests());
    }

    @Test
    void anAccount_receivesAtMostFiveLinksPerHour() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);                       // 1
        for (int i = 0; i < 4; i++) {
            resend(email, ip()).andExpect(status().isOk());   // 2..5, desde direcciones distintas
        }
        verify(emailService, times(5)).sendEmailVerificationEmail(eq(email), any(), any());

        // El tope por hora de la cuenta descarta el envio sin avisar (respuesta igual a las demas).
        resend(email, ip()).andExpect(status().isOk());

        verify(emailService, times(5)).sendEmailVerificationEmail(eq(email), any(), any());
    }

    // ------------------------------------------------------------- registro repetido

    @Test
    void registeringAgainAPendingEmail_replacesThePendingAccount() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String firstToken = lastVerificationToken(email);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson(email, "segunda-clave-9", "Beatriz")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Beatriz"))
                .andExpect(jsonPath("$.token").doesNotExist());

        // Una sola cuenta, con los datos nuevos; el enlace anterior ya no sirve.
        assertThat(userRepository.findAll().stream().filter(u -> email.equals(u.getEmail()))).hasSize(1);
        verifyToken(firstToken, ip()).andExpect(status().isBadRequest());

        verifyToken(lastVerificationToken(email), ip()).andExpect(status().isOk());

        // Quedo la contrasena nueva, no la anterior.
        login(email, "segunda-clave-9");
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anAlreadyVerifiedAccount_isNeverReplaced() throws Exception {
        String email = newEmail();
        registerCustomer(email);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson(email, "intruso-clave-9", "Intruso")))
                .andExpect(status().isConflict());

        // Sigue siendo la cuenta original, con su contrasena.
        assertThat(userOf(email).getName()).isEqualTo("Ana");
        login(email, PASSWORD);
    }

    // ------------------------------------------------------------- administracion

    @Test
    void anAdministratorCreatesVerifiedAccounts_thatCanLogInAtOnce() throws Exception {
        String email = "empleado-" + shortId() + "@test.com";

        userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(email).name("Eva").lastName("Gomez").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build());

        assertThat(userOf(email).getEmailVerifiedAt()).isNotNull();
        login(email, PASSWORD);

        // Solo la bienvenida: no se pide verificar nada.
        verify(emailService).sendWelcomeEmail(eq(email), any());
        verify(emailService, never()).sendEmailVerificationEmail(any(), any(), any());
    }

    @Test
    void anAdministratorChangingACustomersEmail_leavesItPendingUntilConfirmed() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        String newAddress = newEmail();
        registerCustomer(email);
        clearInvocations(emailService);

        mockMvc.perform(put("/api/users/{id}", userOf(email).getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("Ana", "Lopez", newAddress)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.pendingEmail").value(newAddress));

        verify(emailService).sendEmailChangeConfirmationEmail(eq(newAddress), any(), any());

        // El cliente sigue entrando con su correo actual hasta confirmar el nuevo.
        login(email, PASSWORD);
    }

    @Test
    void anAdministratorChangingAnEmployeesEmail_appliesAtOnce() throws Exception {
        String admin = adminToken();
        String email = "empleado-" + shortId() + "@test.com";
        String newAddress = "empleado-nuevo-" + shortId() + "@test.com";
        UUID id = userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(email).name("Eva").lastName("Gomez").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build())
                .getExternalId();

        mockMvc.perform(put("/api/users/{id}", id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("Eva", "Gomez", newAddress)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(newAddress))
                .andExpect(jsonPath("$.pendingEmail").doesNotExist());

        login(newAddress, PASSWORD);
    }

    @Test
    void anAdministratorCorrectingAPendingCustomersEmail_asksToVerifyTheNewAddress() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        String corrected = newEmail();
        registerPendingCustomer(email);

        mockMvc.perform(put("/api/users/{id}", userOf(email).getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("Ana", "Lopez", corrected)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(corrected));

        verifyToken(lastVerificationToken(corrected), ip()).andExpect(status().isOk());
        login(corrected, PASSWORD);
    }

    // ------------------------------------------------------------- cambio de correo (opcion B)

    @Test
    void changingTheEmail_keepsTheCurrentOneUntilTheNewOneIsConfirmed() throws Exception {
        String email = newEmail();
        String newAddress = newEmail();
        String session = registerCustomer(email);

        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("Ana", "Lopez", newAddress)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.pendingEmail").value(newAddress));

        // El correo de confirmacion va a la direccion NUEVA.
        verify(emailService).sendEmailChangeConfirmationEmail(eq(newAddress), any(), any());

        // Hasta confirmar: el correo actual sigue entrando y el nuevo todavia no existe.
        login(email, PASSWORD);
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(newAddress, PASSWORD)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(jsonPath("$.pendingEmail").value(newAddress));

        // Al confirmar: el correo se reemplaza, se inicia la sesion con la direccion nueva.
        String body = verifyToken(lastChangeToken(newAddress), ip()).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String newSession = JsonPath.read(body, "$.token");

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(newSession)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(newAddress))
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(jsonPath("$.pendingEmail").doesNotExist());

        login(newAddress, PASSWORD);
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isUnauthorized());
        // La sesion anterior (a nombre del correo viejo) ya no sirve.
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isUnauthorized());

        // Un cambio de correo no es una cuenta nueva: no lleva bienvenida.
        verify(emailService, never()).sendWelcomeEmail(any(), any());
        // Reabrir el mismo enlace avisa que ya esta confirmado, sin iniciar otra sesion.
        verifyToken(lastChangeToken(newAddress), ip())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_VERIFIED"))
                .andExpect(jsonPath("$.token").doesNotExist());
    }

    @Test
    void changingToAnEmailAlreadyInUse_isRejected() throws Exception {
        String taken = newEmail();
        registerCustomer(taken);
        String session = registerCustomer();

        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("Ana", "Lopez", taken)))
                .andExpect(status().isConflict());
    }

    @Test
    void ifTheNewAddressIsTakenBeforeConfirming_theChangeCannotBeApplied() throws Exception {
        String email = newEmail();
        String wanted = newEmail();
        String session = registerCustomer(email);

        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("Ana", "Lopez", wanted)))
                .andExpect(status().isOk());
        String token = lastChangeToken(wanted);

        registerCustomer(wanted);   // otra persona se queda con esa direccion

        verifyToken(token, ip()).andExpect(status().isConflict());
        assertThat(userOf(email)).isNotNull();
    }

    @Test
    void theConfirmationOfAChange_canBeResent_withTheSameLimits() throws Exception {
        String email = newEmail();
        String newAddress = newEmail();
        String session = registerCustomer(email);

        // Sin cambio pendiente no hay nada que reenviar (otro cliente, para no gastar el limite de este).
        String other = registerCustomer();
        mockMvc.perform(post("/api/users/me/email-verification").header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isConflict());

        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateJson("Ana", "Lopez", newAddress)))
                .andExpect(status().isOk());

        // Primer reenvio: llega. El segundo, sin esperar los 60 segundos, se rechaza con 429.
        mockMvc.perform(post("/api/users/me/email-verification").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isNoContent());
        verify(emailService, times(2)).sendEmailChangeConfirmationEmail(eq(newAddress), any(), any());

        mockMvc.perform(post("/api/users/me/email-verification").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    // ------------------------------------------------------------- recuperacion

    @Test
    void forgotPassword_onAPendingAccount_sendsTheVerificationLinkInstead() throws Exception {
        String pending = newEmail();
        String verified = newEmail();
        registerPendingCustomer(pending);
        registerCustomer(verified);
        clearInvocations(emailService);

        String forPending = forgot(pending, ip()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String forVerified = forgot(verified, ip()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String forUnknown = forgot(newEmail(), ip()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        // Misma respuesta publica en los tres casos.
        assertThat(forPending).isEqualTo(forVerified).isEqualTo(forUnknown);

        // Solo la cuenta pendiente recibe algo, y es el enlace de verificacion.
        verify(emailService, times(1)).sendEmailVerificationEmail(eq(pending), any(), any());
        verify(emailService, never()).sendEmailVerificationEmail(eq(verified), any(), any());
    }

    // ------------------------------------------------------------- sesion

    @Test
    void aTokenOfAnAccountThatIsNoLongerVerified_isRejected() throws Exception {
        String email = newEmail();
        String session = registerCustomer(email);

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isOk());

        transaction().executeWithoutResult(status -> {
            UserEntity user = userRepository.findByEmail(email).orElseThrow();
            user.setEmailVerifiedAt(null);
            userRepository.save(user);
        });

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aPendingAccountHasNoWayIntoProtectedEndpoints() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);

        mockMvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/carts")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/orders/user")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------- helpers

    private static String newEmail() {
        return "verif-" + shortId() + "@test.com";
    }

    /** Direccion IP distinta para cada llamada: los limites son por IP y por correo. */
    private static String ip() {
        int n = ADDRESSES.incrementAndGet();
        return "10.20." + (n / 250) + "." + (n % 250 + 1);
    }

    private UserEntity userOf(String email) {
        return userRepository.findByEmail(email).orElseThrow();
    }

    private List<EmailVerificationTokenEntity> tokensOf(String email) {
        return transaction().execute(status -> tokenRepository.findAll().stream()
                .filter(token -> token.getUser().getEmail().equals(email))
                .toList());
    }

    private String lastVerificationToken(String email) {
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService, atLeastOnce()).sendEmailVerificationEmail(eq(email), any(), link.capture());
        return tokenOf(link.getValue());
    }

    private String lastChangeToken(String newEmail) {
        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService, atLeastOnce()).sendEmailChangeConfirmationEmail(eq(newEmail), any(), link.capture());
        return tokenOf(link.getValue());
    }

    private static String tokenOf(String link) {
        assertThat(link).contains("/verify-email?token=");
        return URLDecoder.decode(link.substring(link.indexOf("token=") + 6), StandardCharsets.UTF_8);
    }

    private ResultActions verifyToken(String token, String address) throws Exception {
        return mockMvc.perform(post("/api/auth/verify-email")
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\": \"" + token + "\"}"));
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

    private ResultActions forgot(String email, String address) throws Exception {
        return mockMvc.perform(post("/api/auth/forgot-password")
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"" + email + "\"}"));
    }

    private static String registerJson(String email, String password, String name) {
        return """
                {"name": "%s", "lastName": "Lopez", "email": "%s", "password": "%s", "birthDate": "1990-05-20"}
                """.formatted(name, email, password);
    }

    private static String updateJson(String name, String lastName, String email) {
        return """
                {"name": "%s", "lastName": "%s", "email": "%s", "birthDate": "1990-05-20"}
                """.formatted(name, lastName, email);
    }

    private <T> List<T> runAtTheSameTime(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch go = new CountDownLatch(1);

        try {
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }

            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(120, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
