package com.utn.vinoteca.integration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import com.jayway.jsonpath.JsonPath;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.user.dto.UserRequestDTO;
import com.utn.vinoteca.features.user.service.IUserService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Base de los tests de punta a punta por HTTP: la aplicacion completa
 * (filtros de seguridad, JWT, validacion, servicios y MySQL real).
 */
public abstract class AbstractHttpIntegrationTest extends AbstractMySqlIntegrationTest {

    protected static final String PASSWORD = "clave-segura-1";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    protected IUserService userService;

    protected MockMvc mockMvc;

    @BeforeEach
    void setUpMockMvc() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    /**
     * Registra un cliente por la API publica, VERIFICA su correo directamente en la base (la
     * verificacion real se prueba en EmailVerificationIntegrationTest) e inicia sesion. Devuelve
     * el token de sesion.
     */
    protected String registerCustomer(String email) throws Exception {
        registerPendingCustomer(email);
        markEmailVerified(email);

        return login(email, PASSWORD);
    }

    /** Registra un cliente por la API publica; queda PENDIENTE de verificar su correo (sin sesion). */
    protected ResultActions registerPendingCustomer(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Ana", "lastName": "Lopez", "email": "%s", "password": "%s", "birthDate": "1990-05-20"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated());
    }

    /** Marca como verificado el correo de un usuario, sin pasar por el enlace. */
    protected void markEmailVerified(String email) {
        transaction().executeWithoutResult(status -> {
            var user = userRepository.findByEmail(email).orElseThrow();
            user.setEmailVerifiedAt(LocalDateTime.now());
            userRepository.save(user);
        });
    }

    protected String registerCustomer() throws Exception {
        return registerCustomer("cliente-" + shortId() + "@test.com");
    }

    protected String adminToken() throws Exception {
        String email = "admin-" + shortId() + "@test.com";

        userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(email)
                .name("Admin")
                .lastName("Test")
                .password(PASSWORD)
                .role(Roles.ROLE_ADMIN)
                .build());

        return login(email, PASSWORD);
    }

    protected String login(String username, String password) throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(username, password)))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return JsonPath.read(body, "$.token");
    }

    /** Todos los usuarios de un listado de gestion, recorriendo sus paginas. */
    protected List<Map<String, Object>> allUsers(String token, String path) throws Exception {
        List<Map<String, Object>> users = new ArrayList<>();
        int page = 0;
        int totalPages;

        do {
            String body = mockMvc.perform(get(path).param("page", String.valueOf(page)).param("size", "100")
                            .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            users.addAll(JsonPath.<List<Map<String, Object>>>read(body, "$.content"));
            totalPages = JsonPath.read(body, "$.page.totalPages");
        } while (++page < totalPages);

        return users;
    }

    protected static String bearer(String token) {
        return "Bearer " + token;
    }

    protected static String shortId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    protected static String loginJson(String username, String password) {
        return """
                {"username": "%s", "password": "%s"}
                """.formatted(username, password);
    }
}
