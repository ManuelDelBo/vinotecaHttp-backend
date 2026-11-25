package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.features.auth.CredentialsRepository;
import com.utn.corralon.features.auth.JwtService;
import com.utn.corralon.features.auth.PasswordResetTokenService;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.dto.UserResponseDTO;
import com.utn.corralon.features.user.dto.UserUpdateDTO;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.userdetails.User;
import org.springframework.test.web.servlet.ResultActions;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Etapa 5: edicion de usuarios por administradores (USR-01) y cambio y
 * recuperacion de contrasena (USR-03).
 */
class UsersAndPasswordsIntegrationTest extends AbstractHttpIntegrationTest {

    private static final String NEW_PASSWORD = "otra-clave-segura-2";

    @Autowired
    private CredentialsRepository credentialsRepository;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private PasswordResetTokenService resetTokens;

    // ------------------------------------------------------------- USR-01

    @Test
    void admin_editsAnEmployee_withoutHavingToSendAPassword() throws Exception {
        String admin = adminToken();
        String email = "empleado-" + shortId() + "@test.com";
        UUID id = createStaff(email, Roles.ROLE_EMPLOYEE).getExternalId();
        String newEmail = "renombrado-" + shortId() + "@test.com";

        update(admin, id, userJson("Carla", "Gomez", newEmail, null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Carla"))
                .andExpect(jsonPath("$.email").value(newEmail))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_EMPLOYEE"));

        // La contrasena no cambio: entra con el email nuevo y la clave de siempre.
        login(newEmail, PASSWORD);
    }

    @Test
    void admin_changesRolesOnlyBetweenAdminAndEmployee() throws Exception {
        String admin = adminToken();
        String email = "empleado-" + shortId() + "@test.com";
        UUID id = createStaff(email, Roles.ROLE_EMPLOYEE).getExternalId();

        update(admin, id, userJson("Ana", "Lopez", email, "ROLE_ADMIN", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("ROLE_ADMIN"));

        update(admin, id, userJson("Ana", "Lopez", email, "ROLE_EMPLOYEE", null))
                .andExpect(status().isOk());

        update(admin, id, userJson("Ana", "Lopez", email, "ROLE_CUSTOMER", null))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("no puede convertirse en cliente")));
    }

    @Test
    void admin_editsOnlyTheBasicDataOfACustomer() throws Exception {
        String admin = adminToken();
        String email = "cliente-" + shortId() + "@test.com";
        registerCustomer(email);
        UUID id = userRepository.findByEmail(email).orElseThrow().getExternalId();

        update(admin, id, userJson("Nuevo", "Nombre", email, null, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Nuevo"))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_CUSTOMER"));

        update(admin, id, userJson("Nuevo", "Nombre", email, "ROLE_EMPLOYEE", null))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("cliente no puede convertirse")));

        update(admin, id, userJson("Nuevo", "Nombre", email, null, NEW_PASSWORD))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("contraseña de un cliente")));

        // Su contrasena sigue siendo la que eligio.
        login(email, PASSWORD);
    }

    @Test
    void edit_rejectsADuplicatedEmailAndInvalidData() throws Exception {
        String admin = adminToken();
        String taken = "ocupado-" + shortId() + "@test.com";
        createStaff(taken, Roles.ROLE_EMPLOYEE);
        String email = "empleado-" + shortId() + "@test.com";
        UUID id = createStaff(email, Roles.ROLE_EMPLOYEE).getExternalId();

        update(admin, id, userJson("Ana", "Lopez", taken, null, null)).andExpect(status().isConflict());
        update(admin, id, userJson("A", "Lopez", email, null, null)).andExpect(status().isBadRequest());
        update(admin, id, userJson("Ana", "Lopez", "sin-arroba", null, null)).andExpect(status().isBadRequest());
        update(admin, id, userJson("Ana", "Lopez", email, null, "corta")).andExpect(status().isBadRequest());
        update(admin, id, userJson("Ana", "Lopez", email, "ROLE_INEXISTENTE", null)).andExpect(status().isBadRequest());
    }

    @Test
    void admin_cannotChangeTheirOwnRole_butCanEditTheirOtherData() throws Exception {
        String email = "admin-" + shortId() + "@test.com";
        UUID id = createStaff(email, Roles.ROLE_ADMIN).getExternalId();
        String token = login(email, PASSWORD);

        update(token, id, userJson("Ana", "Lopez", email, "ROLE_EMPLOYEE", null))
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("tu propio rol")));

        update(token, id, userJson("Otro", "Nombre", email, "ROLE_ADMIN", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Otro"));
    }

    @Test
    void theLastActiveAdmin_cannotLoseTheRole() {
        disableEveryAdmin();
        String email = "unico-admin-" + shortId() + "@test.com";
        UserResponseDTO onlyAdmin = createStaff(email, Roles.ROLE_ADMIN);

        UserUpdateDTO demotion = UserUpdateDTO.builder()
                .name("Ana").lastName("Lopez").email(email).role(Roles.ROLE_EMPLOYEE).build();

        assertThatThrownBy(() -> userService.update(onlyAdmin.getExternalId(), demotion, "otro.actor@test.com"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("administrador activo");

        assertThat(enabledAdmins()).isEqualTo(1);
    }

    @RepeatedTest(10)
    void twoAdminsDemotingEachOtherAtTheSameTime_alwaysLeaveOneAdmin() throws Exception {
        disableEveryAdmin();
        String firstEmail = "admin-a-" + shortId() + "@test.com";
        String secondEmail = "admin-b-" + shortId() + "@test.com";
        UserResponseDTO first = createStaff(firstEmail, Roles.ROLE_ADMIN);
        UserResponseDTO second = createStaff(secondEmail, Roles.ROLE_ADMIN);

        List<Object> outcomes = runAtTheSameTime(List.<Callable<Object>>of(
                () -> userService.update(second.getExternalId(), demotion(secondEmail), firstEmail),
                () -> userService.update(first.getExternalId(), demotion(firstEmail), secondEmail)
        ));

        assertThat(outcomes.stream().filter(UserResponseDTO.class::isInstance)).hasSize(1);
        assertThat(outcomes.stream().filter(Throwable.class::isInstance))
                .singleElement()
                .isInstanceOf(BusinessRuleException.class);
        assertThat(enabledAdmins()).isEqualTo(1);
    }

    @Test
    void editingUsers_requiresAnAdministrator() throws Exception {
        String email = "empleado-" + shortId() + "@test.com";
        UUID id = createStaff(email, Roles.ROLE_EMPLOYEE).getExternalId();
        String employee = login(email, PASSWORD);

        update(employee, id, userJson("Ana", "Lopez", email, "ROLE_ADMIN", null))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------- USR-03: cambio

    @Test
    void user_changesTheirPassword_providingTheCurrentOne() throws Exception {
        String email = "cliente-" + shortId() + "@test.com";
        String token = registerCustomer(email);

        changePassword(token, "no-es-la-actual", NEW_PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("actual no es correcta")));

        changePassword(token, PASSWORD, PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(content().string(containsString("diferente de la actual")));

        changePassword(token, PASSWORD, "corta").andExpect(status().isBadRequest());

        changePassword(token, PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent());

        login(email, NEW_PASSWORD);
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(put("/api/users/me/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------- USR-03: recuperacion

    @Test
    void forgotPassword_answersTheSame_whetherTheEmailExistsOrNot() throws Exception {
        String email = "cliente-" + shortId() + "@test.com";
        registerCustomer(email);
        clearInvocations(emailService);

        String forExisting = forgot(email, "198.51.100.101")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String forUnknown = forgot("nadie-" + shortId() + "@test.com", "198.51.100.101")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(forExisting).isEqualTo(forUnknown).isNotBlank();

        // La cuenta existente recibe el enlace por correo; la inexistente, nada (y no se nota en la respuesta).
        verify(emailService, times(1)).sendPasswordResetEmail(eq(email), any(), any());
        verifyNoMoreInteractions(emailService);
    }

    @Test
    void resetPassword_worksOnce_andInvalidatesEveryEarlierLink() throws Exception {
        String email = "cliente-" + shortId() + "@test.com";
        registerCustomer(email);

        String firstToken = requestResetToken(email, "198.51.100.102");
        String secondToken = requestResetToken(email, "198.51.100.102");

        reset(secondToken, "corta", "198.51.100.102").andExpect(status().isBadRequest());

        reset(secondToken, NEW_PASSWORD, "198.51.100.102").andExpect(status().isOk());
        login(email, NEW_PASSWORD);

        // Mismo enlace otra vez, y el enlace anterior: ya no sirven.
        reset(secondToken, "tercera-clave-3", "198.51.100.102")
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("no es válido o ya venció")));
        reset(firstToken, "tercera-clave-3", "198.51.100.102").andExpect(status().isBadRequest());

        login(email, NEW_PASSWORD);
    }

    @Test
    void resetTokensAndSessionTokens_areNotInterchangeable() throws Exception {
        String email = "cliente-" + shortId() + "@test.com";
        String sessionToken = registerCustomer(email);
        String resetToken = requestResetToken(email, "198.51.100.103");

        // Un enlace de recuperacion no sirve para operar como el usuario.
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(resetToken)))
                .andExpect(status().isUnauthorized());

        // Y un token de sesion (propio o fabricado para otro) no cambia contrasenas.
        String forged = jwtService.generateToken(User.withUsername(email).password("").authorities("X").build());

        reset(sessionToken, NEW_PASSWORD, "198.51.100.103").andExpect(status().isBadRequest());
        reset(forged, NEW_PASSWORD, "198.51.100.103").andExpect(status().isBadRequest());
        reset("no-es-un-token", NEW_PASSWORD, "198.51.100.103").andExpect(status().isBadRequest());

        login(email, PASSWORD);
    }

    @Test
    void forgotPassword_isRateLimited_theSameWayForUnknownEmails() throws Exception {
        String email = "cliente-" + shortId() + "@test.com";
        registerCustomer(email);
        String unknown = "nadie-" + shortId() + "@test.com";

        for (String target : List.of(email, unknown)) {
            for (int attempt = 1; attempt <= 5; attempt++) {
                forgot(target, "198.51.100.104").andExpect(status().isOk());
            }
            forgot(target, "198.51.100.104").andExpect(status().isTooManyRequests());
        }
    }

    // ------------------------------------------------------------- helpers

    private UserUpdateDTO demotion(String email) {
        return UserUpdateDTO.builder().name("Ana").lastName("Lopez").email(email).role(Roles.ROLE_EMPLOYEE).build();
    }

    private UserResponseDTO createStaff(String email, Roles role) {
        return userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(email).name("Staff").lastName("Test").password(PASSWORD).role(role).build());
    }

    private ResultActions update(String token, UUID id, String body) throws Exception {
        return mockMvc.perform(put("/api/users/{id}", id)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));
    }

    private static String userJson(String name, String lastName, String email, String role, String password) {
        return """
                {"name": "%s", "lastName": "%s", "email": "%s", "role": %s, "password": %s}
                """.formatted(name, lastName, email,
                role == null ? "null" : "\"" + role + "\"",
                password == null ? "null" : "\"" + password + "\"");
    }

    private ResultActions changePassword(String token, String current, String next) throws Exception {
        return mockMvc.perform(put("/api/users/me/password")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\": \"" + current + "\", \"newPassword\": \"" + next + "\"}"));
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

    /**
     * Pide la recuperacion y emite un token valido para la cuenta. El envio
     * del enlace por correo esta pendiente, asi que el token se genera con el
     * mismo servicio que usara el envio.
     */
    private String requestResetToken(String email, String address) throws Exception {
        forgot(email, address).andExpect(status().isOk());

        String passwordHash = credentialsRepository.findByUsername(email).orElseThrow().getPassword();
        return resetTokens.issue(email, passwordHash);
    }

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
