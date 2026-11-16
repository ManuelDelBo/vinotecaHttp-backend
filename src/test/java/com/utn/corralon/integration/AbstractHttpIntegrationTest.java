package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.service.IUserService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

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

    /** Registra un cliente por la API publica y devuelve el token que entrega el registro. */
    protected String registerCustomer(String email) throws Exception {
        String body = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Ana", "lastName": "Lopez", "email": "%s", "password": "%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();

        return JsonPath.read(body, "$.token");
    }

    protected String registerCustomer() throws Exception {
        return registerCustomer("cliente-" + shortId() + "@test.com");
    }

    protected String adminToken() throws Exception {
        String email = "admin-" + shortId() + "@test.com";

        userService.create(UserRequestDTO.builder()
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
