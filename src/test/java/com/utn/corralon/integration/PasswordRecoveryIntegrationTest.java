package com.utn.corralon.integration;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.jayway.jsonpath.JsonPath;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import javax.crypto.SecretKey;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.auth.CredentialsRepository;
import com.utn.corralon.features.auth.PasswordResetTokenService;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Recuperacion de contrasena con el envio del correo habilitado: a quien recibe el correo y a quien no,
 * el enlace (un solo uso, 30 minutos), el cambio de contrasena con la sesion abierta y las respuestas
 * que no revelan si una cuenta existe.
 */
@TestPropertySource(properties = {
        "app.password-recovery.enabled=true",
        "app.password-recovery.max-requests-per-hour-per-account=3"
})
class PasswordRecoveryIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private CredentialsRepository credentialsRepository;

    @Autowired
    private PasswordResetTokenService resetTokens;

    private static final String NEW_PASSWORD = "nueva-clave-segura-7";

    @Value("${jwt.secret}")
    private String jwtSecret;

    // ------------------------------------------------------------ a quien le llega el correo

    @Test
    void anActiveVerifiedAccount_receivesExactlyOneRecoveryEmail_withALinkToTheResetPage() throws Exception {
        String email = newEmail();
        registerCustomer(email);
        clearInvocations(emailService);

        forgot(email, ip()).andExpect(status().isOk());

        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService, times(1)).sendPasswordResetEmail(eq(email), eq("Ana"), link.capture());
        assertThat(link.getValue()).contains("/reset-password?token=");
        // Un solo correo en total: ni verificacion ni bienvenida.
        verify(emailService, never()).sendEmailVerificationEmail(any(), any(), any());
        verify(emailService, never()).sendWelcomeEmail(any(), any());
    }

    @Test
    void aPendingAccount_receivesTheVerificationEmail_andNeverTheRecoveryOne() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        clearInvocations(emailService);

        forgot(email, ip()).andExpect(status().isOk());

        verify(emailService, times(1)).sendEmailVerificationEmail(eq(email), any(), any());
        verify(emailService, never()).sendPasswordResetEmail(any(), any(), any());
    }

    @Test
    void aPendingAccountCannotResetItsPassword_evenWithAValidlySignedToken() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        String hash = credentialsRepository.findByUsername(email).orElseThrow().getPassword();
        String token = resetTokens.issue(email, hash);

        reset(token, NEW_PASSWORD, ip()).andExpect(status().isBadRequest());

        // La contrasena original sigue siendo la unica.
        assertThat(credentialsRepository.findByUsername(email).orElseThrow().getPassword()).isEqualTo(hash);
    }

    @Test
    void unknownDisabledAndDeletedAccounts_receiveNoEmailAtAll() throws Exception {
        String admin = adminToken();

        String disabled = newEmail();
        registerCustomer(disabled);
        mockMvc.perform(delete("/api/users/{id}", userOf(disabled).getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());

        String anonymized = newEmail();
        registerCustomer(anonymized);
        UUID anonymizedId = userOf(anonymized).getExternalId();
        mockMvc.perform(delete("/api/users/{id}", anonymizedId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/users/{id}/permanent", anonymizedId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmEmail\": \"" + anonymized + "\"}"))
                .andExpect(status().isOk());

        clearInvocations(emailService);

        forgot(newEmail(), ip()).andExpect(status().isOk());       // inexistente
        forgot(disabled, ip()).andExpect(status().isOk());         // deshabilitada
        forgot(anonymized, ip()).andExpect(status().isOk());       // ya eliminada

        verifyNoInteractions(emailService);
    }

    @Test
    void theAnswer_isTheSameForEveryKindOfAccount() throws Exception {
        String verified = newEmail();
        registerCustomer(verified);
        String pending = newEmail();
        registerPendingCustomer(pending);

        List<String> bodies = List.of(
                forgot(verified, ip()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                forgot(pending, ip()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),
                forgot(newEmail(), ip()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        assertThat(bodies).allMatch(body -> body.equals(bodies.get(0))).allMatch(body -> !body.isBlank());
    }

    // ------------------------------------------------------------ el enlace

    @Test
    void theEmailedLink_changesThePassword_once_andTheNewPasswordLogsIn() throws Exception {
        String email = newEmail();
        registerCustomer(email);

        String first = requestLink(email);
        String second = requestLink(email);

        reset(second, NEW_PASSWORD, ip()).andExpect(status().isOk());

        // Con la nueva contrasena se ingresa; con la anterior ya no.
        login(email, NEW_PASSWORD);
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isUnauthorized());

        // Un solo uso, y el enlace anterior tambien quedo invalido.
        reset(second, "tercera-clave-3", ip())
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no es válido o ya venció")));
        reset(first, "tercera-clave-3", ip()).andExpect(status().isBadRequest());
        login(email, NEW_PASSWORD);

        // Se avisa del cambio por correo.
        verify(emailService).sendPasswordChangedEmail(eq(email), any());
    }

    @Test
    void theLinkWorksEvenWithASessionOpenInTheSameBrowser() throws Exception {
        String email = newEmail();
        String session = registerCustomer(email);
        String link = requestLink(email);

        // El pedido llega con el token de sesion en la cabecera (el frontend lo agrega si hay sesion).
        mockMvc.perform(post("/api/auth/reset-password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .with(request -> {
                            request.setRemoteAddr(ip());
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\": \"" + link + "\", \"newPassword\": \"" + NEW_PASSWORD + "\"}"))
                .andExpect(status().isOk());

        login(email, NEW_PASSWORD);

        // Limitacion conocida (documentada): la sesion que ya estaba abierta sigue vigente.
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isOk());
    }

    @Test
    void anotherAccountsLink_doesNotChangeThisAccountsPassword() throws Exception {
        String mine = newEmail();
        String other = newEmail();
        registerCustomer(mine);
        registerCustomer(other);

        String othersLink = requestLink(other);
        reset(othersLink, NEW_PASSWORD, ip()).andExpect(status().isOk());

        login(mine, PASSWORD);
        login(other, NEW_PASSWORD);
    }

    // ------------------------------------------------------------ limites

    @Test
    void atMostThreeRequestsPerHourPerAccount_whateverTheIp_withTheSameAnswerForUnknownEmails() throws Exception {
        String email = newEmail();
        String unknown = newEmail();
        registerCustomer(email);
        clearInvocations(emailService);

        for (String target : List.of(email, unknown)) {
            // Tres pedidos (cada uno desde otra IP, para que no actue el limite por correo+IP).
            for (int i = 0; i < 3; i++) {
                forgot(target, ip()).andExpect(status().isOk());
            }
            // El cuarto: 429 igual para la cuenta existente y la inexistente.
            forgot(target, ip())
                    .andExpect(status().isTooManyRequests())
                    .andExpect(content().string(containsString("demasiados enlaces")));
        }

        // Solo los tres primeros de la cuenta real enviaron correo.
        verify(emailService, times(3)).sendPasswordResetEmail(eq(email), any(), any());
        verify(emailService, never()).sendPasswordResetEmail(eq(unknown), any(), any());
    }

    @Test
    void theAccountLimitIsPerAccount_otherAccountsAreNotAffected() throws Exception {
        String busy = newEmail();
        String calm = newEmail();
        registerCustomer(busy);
        registerCustomer(calm);

        for (int i = 0; i < 3; i++) {
            forgot(busy, ip()).andExpect(status().isOk());
        }
        forgot(busy, ip()).andExpect(status().isTooManyRequests());

        forgot(calm, ip()).andExpect(status().isOk());
    }

    @Test
    void theStatusEndpoint_saysTheFeatureIsEnabled_withoutNeedingAnAccount() throws Exception {
        mockMvc.perform(get("/api/auth/password-recovery"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true));
    }


    // ------------------------------------------------------------ politica de la contrasena nueva

    @Test
    void theNewPasswordPolicy_isEnforcedByTheBackend_evenWithoutTheFrontend() throws Exception {
        String email = newEmail();
        registerCustomer(email);
        String link = requestLink(email);

        // Rechazadas (400): 7 caracteres, sin numeros, sin letras. El enlace sigue vigente porque nada cambio.
        reset(link, "abcdef1", ip()).andExpect(status().isBadRequest());
        reset(link, "sololetrasaqui", ip()).andExpect(status().isBadRequest());
        reset(link, "1234567890", ip()).andExpect(status().isBadRequest());
        login(email, PASSWORD);

        // Aceptada: 8 caracteres con letras y numeros (sin mayusculas ni simbolos).
        reset(link, "abcdefg1", ip()).andExpect(status().isOk());
        login(email, "abcdefg1");
    }

    @Test
    void thePasswordPolicy_alsoAppliesToRegistrationAndToTheChangeWithASession() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Ana\", \"lastName\": \"Lopez\", \"email\": \"" + newEmail()
                                + "\", \"password\": \"12345678\", \"birthDate\": \"1990-05-20\"}"))
                .andExpect(status().isBadRequest());

        String email = newEmail();
        String session = registerCustomer(email);
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/users/me/password")
                        .header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\": \"" + PASSWORD + "\", \"newPassword\": \"sololetrasaqui\"}"))
                .andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------ no reutilizar la contrasena actual

    @Test
    void theCurrentPasswordCannotBeReused_theLinkKeepsWorking_andADifferentOneIsAccepted() throws Exception {
        String email = newEmail();
        registerCustomer(email);
        String link = requestLink(email);

        // Igual a la vigente: rechazada con un mensaje claro, sin sesion y sin consumir el enlace.
        String body = reset(link, PASSWORD, ip())
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("La nueva contraseña debe ser diferente de la actual")))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(link).doesNotContain("token");
        login(email, PASSWORD);

        // Con otra distinta, el mismo enlace funciona.
        reset(link, NEW_PASSWORD, ip()).andExpect(status().isOk());
        login(email, NEW_PASSWORD);
    }

    @Test
    void afterTheChange_theNewPasswordBecomesTheOneThatCannotBeReusedNext() throws Exception {
        String email = newEmail();
        registerCustomer(email);
        reset(requestLink(email), NEW_PASSWORD, ip()).andExpect(status().isOk());

        reset(requestLink(email), NEW_PASSWORD, ip())
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("diferente de la actual")));
    }

    // ------------------------------------------------------------ enlace vencido o reutilizado

    @Test
    void anExpiredLink_isRejected_withTheGenericMessage_andNoSession() throws Exception {
        String email = newEmail();
        registerCustomer(email);
        String hash = credentialsRepository.findByUsername(email).orElseThrow().getPassword();
        String expired = expiredLink(email, hash);

        reset(expired, NEW_PASSWORD, ip())
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no es válido o ya venció")))
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString(expired))));

        login(email, PASSWORD);
    }

    @Test
    void aReusedLink_isRejected_withNoSession() throws Exception {
        String email = newEmail();
        registerCustomer(email);
        String link = requestLink(email);

        reset(link, NEW_PASSWORD, ip()).andExpect(status().isOk());
        String body = reset(link, "tercera-clave-3", ip())
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("eyJ"); // ningun JWT en la respuesta
        login(email, NEW_PASSWORD);
    }

    // ------------------------------------------------------------ inicio de sesion despues del cambio

    @Test
    void afterTheChange_theResponseIsASessionWithTheAccountsRealRolesAndPermissions() throws Exception {
        String email = newEmail();
        String oldSession = registerCustomer(email);
        String link = requestLink(email);

        String body = reset(link, NEW_PASSWORD, ip())
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String session = JsonPath.read(body, "$.token");

        // Es un token de sesion valido del mismo usuario...
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_CUSTOMER"));

        // ...con los mismos roles y permisos que el token del login normal.
        assertThat(claim(session, "$.sub")).isEqualTo(email);
        List<String> authorities = JsonPath.read(payload(session), "$.roles");
        List<String> loginAuthorities = JsonPath.read(payload(login(email, NEW_PASSWORD)), "$.roles");
        assertThat(authorities).contains("ROLE_CUSTOMER").containsExactlyInAnyOrderElementsOf(loginAuthorities);
        assertThat(authorities).doesNotContain("ROLE_ADMIN", "ROLE_EMPLOYEE");

        // Un token de recuperacion no es una sesion (y el de sesion no recupera): ver otros tests.
        assertThat(session).isNotEqualTo(link).isNotEqualTo(oldSession);
    }

    @Test
    void noSessionIsIssued_whenTheChangeIsNotApplied() throws Exception {
        String email = newEmail();
        registerCustomer(email);
        String link = requestLink(email);

        // Politica incumplida, contrasena igual a la actual y enlace invalido: ninguna devuelve token.
        for (String result : List.of(
                reset(link, "corta1", ip()).andReturn().getResponse().getContentAsString(),
                reset(link, PASSWORD, ip()).andReturn().getResponse().getContentAsString(),
                reset("no-es-un-enlace", NEW_PASSWORD, ip()).andReturn().getResponse().getContentAsString())) {
            assertThat(result).doesNotContain("\"token\"");
        }

        // Y la contrasena no cambio.
        login(email, PASSWORD);
    }

    // ------------------------------------------------------------ el enlace no aparece en logs ni en errores

    @Test
    void theRecoveryToken_neverShowsUpInTheLogsNorInTheErrorMessages() throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        root.addAppender(logs);

        try {
            String email = newEmail();
            registerCustomer(email);
            String link = requestLink(email);

            List<String> responses = List.of(
                    reset(link, "corta1", ip()).andReturn().getResponse().getContentAsString(),
                    reset(link, PASSWORD, ip()).andReturn().getResponse().getContentAsString(),
                    reset(link, NEW_PASSWORD, ip()).andReturn().getResponse().getContentAsString(),
                    reset(link, "tercera-clave-3", ip()).andReturn().getResponse().getContentAsString());

            // El token de recuperacion solo viaja en el correo y en el pedido: nunca vuelve en una respuesta de error.
            assertThat(responses.get(0)).doesNotContain(link);
            assertThat(responses.get(1)).doesNotContain(link);
            assertThat(responses.get(3)).doesNotContain(link);

            String everything = String.join(" | ", logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList());
            assertThat(everything).doesNotContain(link).doesNotContain("reset-password?token");
            // Ni siquiera con las contrasenas.
            assertThat(everything).doesNotContain(NEW_PASSWORD).doesNotContain("tercera-clave-3");
        } finally {
            root.detachAppender(logs);
        }
    }

    // ------------------------------------------------------------ ayudas de esta parte

    /** Enlace con la firma correcta pero que vencio hace un minuto (emitido hace 31): como uno de 30 minutos ya viejo. */
    private String expiredLink(String email, String passwordHash) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        SecretKey key = Keys.hmacShaKeyFor(sha.digest((jwtSecret + "|password-reset").getBytes(StandardCharsets.UTF_8)));
        String fingerprint = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(passwordHash.getBytes(StandardCharsets.UTF_8)), 0, 16);
        Instant issued = Instant.now().minusSeconds(31 * 60);

        return Jwts.builder()
                .subject(email)
                .claim("purpose", "password-reset")
                .claim("pwd", fingerprint)
                .issuedAt(Date.from(issued))
                .expiration(Date.from(issued.plusSeconds(30 * 60)))
                .signWith(key)
                .compact();
    }

    private static String payload(String jwt) {
        return new String(Base64.getUrlDecoder().decode(jwt.split("\\.")[1]), StandardCharsets.UTF_8);
    }

    private static String claim(String jwt, String path) {
        return JsonPath.read(payload(jwt), path);
    }

    // ------------------------------------------------------------ ayudas

    private String requestLink(String email) throws Exception {
        clearInvocations(emailService);
        forgot(email, ip()).andExpect(status().isOk());

        ArgumentCaptor<String> link = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(eq(email), any(), link.capture());

        String raw = link.getValue();
        return URLDecoder.decode(raw.substring(raw.indexOf("token=") + 6), StandardCharsets.UTF_8);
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

    private ResultActions reset(String token, String newPassword, String address) throws Exception {
        return mockMvc.perform(post("/api/auth/reset-password")
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\": \"" + token + "\", \"newPassword\": \"" + newPassword + "\"}"));
    }

    private UserEntity userOf(String email) {
        return userRepository.findByEmail(email).orElseThrow();
    }

    private static String newEmail() {
        return "recupera-" + shortId() + "@test.com";
    }

    private static int nextOctet = 1;

    /** IP distinta en cada llamada: asi solo actua el limite que cada prueba quiere ejercitar. */
    private static synchronized String ip() {
        nextOctet++;
        return "203.0." + (nextOctet / 250) + "." + (nextOctet % 250 + 1);
    }
}
