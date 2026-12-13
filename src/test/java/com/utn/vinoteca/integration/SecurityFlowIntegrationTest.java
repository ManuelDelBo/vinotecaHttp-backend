package com.utn.vinoteca.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.features.auth.CredentialsEntity;
import com.utn.vinoteca.features.auth.CredentialsRepository;
import com.utn.vinoteca.features.auth.JwtService;
import com.utn.vinoteca.features.auth.RequestAuthenticationService;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.auth.RolesRepository;
import com.utn.vinoteca.features.user.dto.UserRequestDTO;
import com.utn.vinoteca.features.user.dto.UserResponseDTO;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 3 de punta a punta: revalidacion del usuario en cada peticion
 * (SEG-02), proteccion de administradores (USR-04), limite de intentos de
 * login y CORS (SEG-05).
 */
class SecurityFlowIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private CredentialsRepository credentialsRepository;

    @Autowired
    private RolesRepository rolesRepository;

    @Autowired
    private RequestAuthenticationService requestAuthenticationService;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Autowired
    private JwtService jwtService;

    // ------------------------------------------------------------- SEG-02

    @Test
    void disabledUser_isRejectedOnTheNextRequest_evenWithAValidToken() throws Exception {
        String admin = adminToken();
        Account customer = registerCustomerAccount();

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(customer.token)))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/users/{id}", customer.externalId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());

        // Mismo token, todavia vigente: ya no sirve.
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(customer.token)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Cuenta deshabilitada"));

        // Tampoco en una ruta publica: un token de una cuenta dada de baja es invalido.
        mockMvc.perform(get("/api/catalog/categories").header(HttpHeaders.AUTHORIZATION, bearer(customer.token)))
                .andExpect(status().isUnauthorized());

        // Sin token, la ruta publica sigue disponible.
        mockMvc.perform(get("/api/catalog/categories")).andExpect(status().isOk());

        // Al reactivarla, el mismo token vuelve a servir.
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/users/{id}/activate", customer.externalId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(customer.token)))
                .andExpect(status().isOk());
    }

    @Test
    void roleChange_appliesImmediately_withoutLoggingInAgain() throws Exception {
        String email = "empleado-" + shortId() + "@test.com";
        UUID userId = createStaff(email, Roles.ROLE_EMPLOYEE).getExternalId();
        String token = login(email, PASSWORD);

        // Un empleado no puede consultar usuarios (permiso USER_READ).
        mockMvc.perform(get("/api/users/{id}", userId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden());

        setRole(email, Roles.ROLE_ADMIN);

        // El token es el mismo (sigue diciendo "empleado"), pero los permisos
        // se leen de la base.
        mockMvc.perform(get("/api/users/{id}", userId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());

        setRole(email, Roles.ROLE_EMPLOYEE);

        mockMvc.perform(get("/api/users/{id}", userId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden());
    }

    @Test
    void loadingTheCurrentUser_takesASingleQuery_evenForAnAdminWithEveryPermit() {
        String email = "admin-" + shortId() + "@test.com";
        createStaff(email, Roles.ROLE_ADMIN);

        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean wasEnabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);

        try {
            long before = statistics.getPrepareStatementCount();

            var user = requestAuthenticationService.loadActiveUser(email);

            assertThat(statistics.getPrepareStatementCount() - before).isEqualTo(1);
            assertThat(user.getAuthorities())
                    .extracting(authority -> authority.getAuthority())
                    .contains("ROLE_ADMIN", "USER_LIST", "USER_DELETE");
        } finally {
            statistics.setStatisticsEnabled(wasEnabled);
        }
    }

    @Test
    void unknownUserInAValidToken_isRejected() throws Exception {
        // Token bien firmado y vigente, pero de un usuario que no existe.
        String token = jwtService.generateToken(User.withUsername("fantasma-" + shortId() + "@test.com")
                .password("")
                .authorities("ROLE_ADMIN", "USER_LIST")
                .build());

        mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Credenciales inválidas"));
    }

    // ------------------------------------------------------------- USR-04

    @Test
    void admin_cannotDisableTheirOwnAccount() throws Exception {
        String email = "admin-" + shortId() + "@test.com";
        UserResponseDTO admin = createStaff(email, Roles.ROLE_ADMIN);
        String token = login(email, PASSWORD);

        mockMvc.perform(delete("/api/users/{id}", admin.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("propia cuenta")));

        // Sigue pudiendo operar.
        mockMvc.perform(get("/api/users/{id}", admin.getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void theLastActiveAdmin_cannotBeDisabled() {
        disableEveryAdmin();
        String email = "unico-admin-" + shortId() + "@test.com";
        UserResponseDTO onlyAdmin = createStaff(email, Roles.ROLE_ADMIN);

        assertThatThrownBy(() -> userService.delete(onlyAdmin.getExternalId(), "otro.actor@test.com"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("administrador activo");

        assertThat(enabledAdmins()).isEqualTo(1);
    }

    @RepeatedTest(10)
    void twoAdminsDisablingEachOtherAtTheSameTime_alwaysLeaveOneActive() throws Exception {
        disableEveryAdmin();
        String firstEmail = "admin-a-" + shortId() + "@test.com";
        String secondEmail = "admin-b-" + shortId() + "@test.com";
        UserResponseDTO first = createStaff(firstEmail, Roles.ROLE_ADMIN);
        UserResponseDTO second = createStaff(secondEmail, Roles.ROLE_ADMIN);

        List<Object> outcomes = runAtTheSameTime(List.<Callable<Object>>of(
                () -> {
                    userService.delete(second.getExternalId(), firstEmail);
                    return "ok";
                },
                () -> {
                    userService.delete(first.getExternalId(), secondEmail);
                    return "ok";
                }
        ));

        // Exactamente una baja se concreta; la otra se rechaza por ser el
        // ultimo administrador. Nunca quedan cero.
        assertThat(outcomes.stream().filter("ok"::equals)).hasSize(1);
        assertThat(outcomes.stream().filter(Throwable.class::isInstance))
                .singleElement()
                .isInstanceOf(BusinessRuleException.class);
        assertThat(enabledAdmins()).isEqualTo(1);
    }

    // ------------------------------------------------------------- SEG-05

    @Test
    void login_isBlockedAfterFiveFailures_onlyForTheAddressThatFailed() throws Exception {
        Account customer = registerCustomerAccount();
        String attacker = "203.0.113.50";

        for (int attempt = 1; attempt <= 5; attempt++) {
            loginFrom(attacker, customer.email, "clave-incorrecta").andExpect(status().isUnauthorized());
        }

        // Sexto intento desde esa direccion: bloqueado, aunque la clave sea la correcta.
        loginFrom(attacker, customer.email, PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(content().string(containsString("Demasiados intentos fallidos")));

        // El dueno de la cuenta, desde otra direccion, entra normalmente: un
        // tercero no puede dejarlo afuera.
        loginFrom("198.51.100.20", customer.email, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void login_countIsResetByASuccessfulLogin() throws Exception {
        Account customer = registerCustomerAccount();
        String address = "198.51.100.30";

        for (int round = 0; round < 2; round++) {
            for (int attempt = 1; attempt <= 4; attempt++) {
                loginFrom(address, customer.email, "clave-incorrecta").andExpect(status().isUnauthorized());
            }
            loginFrom(address, customer.email, PASSWORD).andExpect(status().isOk());
        }
    }

    @Test
    void login_blocksUnknownUsersTheSameWay_soItDoesNotRevealWhichAccountsExist() throws Exception {
        String unknown = "no-existe-" + shortId() + "@test.com";
        String address = "198.51.100.40";

        for (int attempt = 1; attempt <= 5; attempt++) {
            loginFrom(address, unknown, "cualquiera").andExpect(status().isUnauthorized());
        }

        loginFrom(address, unknown, "cualquiera").andExpect(status().isTooManyRequests());
    }

    @Test
    void cors_allowsTheConfiguredOriginAndRejectsOthers() throws Exception {
        mockMvc.perform(options("/api/products/search")
                        .header(HttpHeaders.ORIGIN, "http://localhost:4200")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:4200"));

        mockMvc.perform(options("/api/products/search")
                        .header(HttpHeaders.ORIGIN, "http://otro-sitio.example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }

    // ------------------------------------------------------------- helpers

    private record Account(String email, UUID externalId, String token) {
    }

    private Account registerCustomerAccount() throws Exception {
        String email = "cliente-" + shortId() + "@test.com";

        String body = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Ana", "lastName": "Lopez", "email": "%s", "password": "%s", "birthDate": "1990-05-20"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        // El registro deja la cuenta pendiente (sin token): se verifica el correo y se inicia sesion.
        markEmailVerified(email);

        return new Account(
                email,
                UUID.fromString(JsonPath.read(body, "$.externalId")),
                login(email, PASSWORD));
    }

    private UserResponseDTO createStaff(String email, Roles role) {
        return userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(email)
                .name("Staff")
                .lastName("Test")
                .password(PASSWORD)
                .role(role)
                .build());
    }

    private ResultActions loginFrom(String address, String username, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .with(request -> {
                    request.setRemoteAddr(address);
                    return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(loginJson(username, password)));
    }

    private void setRole(String email, Roles role) {
        transaction().executeWithoutResult(status -> {
            CredentialsEntity credentials = credentialsRepository.findByUsername(email).orElseThrow();
            credentials.getRoles().clear();
            credentials.getRoles().add(rolesRepository.findByRole(role).orElseThrow());
        });
    }

    /** Deja la base descartable sin administradores, para armar un escenario exacto. */
    private void disableEveryAdmin() {
        transaction().executeWithoutResult(status ->
                credentialsRepository.findEnabledByRoleForUpdate(Roles.ROLE_ADMIN).forEach(credentials -> {
                    credentials.setEnabled(false);
                    if (credentials.getUsuario() != null) {
                        credentials.getUsuario().setActive(false);
                    }
                }));
    }

    private long enabledAdmins() {
        return transaction().execute(status ->
                (long) credentialsRepository.findEnabledByRoleForUpdate(Roles.ROLE_ADMIN).size());
    }

    private List<Object> runAtTheSameTime(List<Callable<Object>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch ready = new CountDownLatch(tasks.size());
        CountDownLatch go = new CountDownLatch(1);

        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    try {
                        return task.call();
                    } catch (Throwable error) {
                        return error;
                    }
                }));
            }

            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();

            List<Object> outcomes = new ArrayList<>();
            for (Future<Object> future : futures) {
                outcomes.add(future.get(120, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }
}
