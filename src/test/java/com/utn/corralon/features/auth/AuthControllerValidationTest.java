package com.utn.corralon.features.auth;

import com.utn.corralon.exception.GlobalExceptionHandler;
import com.utn.corralon.features.user.dto.UserResponseDTO;
import com.utn.corralon.features.emailVerification.service.EmailVerificationService;
import com.utn.corralon.features.user.service.PasswordService;
import com.utn.corralon.features.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * VAL-02. Registro y login deben validar los datos en el backend y responder
 * 400 (no 500) cuando son invalidos.
 */
@ExtendWith(MockitoExtension.class)
class AuthControllerValidationTest {

    @Mock
    private AuthService authService;

    @Mock
    private UserService userService;

    @Mock
    private JwtService jwtService;

    @Mock
    private PasswordService passwordService;

    @Mock
    private EmailVerificationService emailVerificationService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new AuthController(authService, userService, jwtService, passwordService, emailVerificationService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    // ---------- POST /api/auth/register ----------

    @Test
    void register_whenBodyIsValid_shouldCreateUser() throws Exception {
        when(userService.register(any())).thenReturn(new UserResponseDTO());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson("\"Ana\"", "\"Lopez\"", "\"ana@test.com\"", "\"clave12345\"")))
                .andExpect(status().isCreated());

        ArgumentCaptor<RegisterRequestDTO> captor = ArgumentCaptor.forClass(RegisterRequestDTO.class);
        verify(userService).register(captor.capture());
        assertThat(captor.getValue().getEmail()).isEqualTo("ana@test.com");
        assertThat(captor.getValue().getName()).isEqualTo("Ana");
    }

    @Test
    void register_shouldReturnThePendingAccountWithoutAnyToken() throws Exception {
        UserResponseDTO created = UserResponseDTO.builder()
                .email("ana@test.com")
                .name("Ana")
                .lastName("Lopez")
                .roles(java.util.List.of(Roles.ROLE_CUSTOMER))
                .active(true)
                .build();

        when(userService.register(any())).thenReturn(created);

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson("\"Ana\"", "\"Lopez\"", "\"ana@test.com\"", "\"clave12345\"")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("ana@test.com"))
                .andExpect(jsonPath("$.name").value("Ana"))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_CUSTOMER"))
                .andExpect(jsonPath("$.emailVerificationRequired").value(true))
                // La cuenta esta pendiente de verificacion: nunca se entrega un token.
                .andExpect(jsonPath("$.token").doesNotExist());

        verifyNoInteractions(jwtService);
    }

    @Test
    void register_whenEmailHasDotBeforeAt_shouldBeAccepted() throws Exception {
        when(userService.register(any())).thenReturn(new UserResponseDTO());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerJson("\"Ana\"", "\"Lopez\"", "\"ana.lopez@gmail.com\"", "\"clave12345\"")))
                .andExpect(status().isCreated());
    }

    @Test
    void register_whenBodyAsksForAnotherRole_shouldIgnoreIt() throws Exception {
        when(userService.register(any())).thenReturn(new UserResponseDTO());

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Ana",
                                  "lastName": "Lopez",
                                  "email": "ana@test.com",
                                  "password": "clave12345",
                                  "birthDate": "1990-05-20",
                                  "role": "ROLE_ADMIN"
                                }
                                """))
                .andExpect(status().isCreated());

        // El DTO de registro no tiene rol: el servicio siempre crea un CUSTOMER.
        verify(userService).register(any(RegisterRequestDTO.class));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidRegistrations")
    void register_whenBodyIsInvalid_shouldReturn400WithoutCreatingUser(
            String description, String body, String invalidField) throws Exception {

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$." + invalidField).exists());

        verifyNoInteractions(userService);
    }

    static Stream<Arguments> invalidRegistrations() {
        String name = "\"Ana\"";
        String lastName = "\"Lopez\"";
        String email = "\"ana@test.com\"";
        String password = "\"clave12345\"";
        return Stream.of(
                Arguments.of("contrasena vacia", registerJson(name, lastName, email, "\"\""), "password"),
                Arguments.of("contrasena nula", registerJson(name, lastName, email, "null"), "password"),
                Arguments.of("contrasena de 7 caracteres", registerJson(name, lastName, email, "\"1234567\""), "password"),
                Arguments.of("contrasena de 7 caracteres con letras y numeros", registerJson(name, lastName, email, "\"abcdef1\""), "password"),
                Arguments.of("contrasena sin numeros", registerJson(name, lastName, email, "\"sololetrasaqui\""), "password"),
                Arguments.of("contrasena sin letras", registerJson(name, lastName, email, "\"1234567890\""), "password"),
                Arguments.of("contrasena de 73 caracteres",
                        registerJson(name, lastName, email, "\"" + "a".repeat(73) + "\""), "password"),
                Arguments.of("email sin arroba", registerJson(name, lastName, "\"ana.test.com\"", password), "email"),
                Arguments.of("email con espacios", registerJson(name, lastName, "\"ana lopez@test.com\"", password), "email"),
                Arguments.of("email nulo", registerJson(name, lastName, "null", password), "email"),
                Arguments.of("email de mas de 255 caracteres",
                        registerJson(name, lastName, "\"" + "a".repeat(250) + "@test.com\"", password), "email"),
                Arguments.of("nombre vacio", registerJson("\"   \"", lastName, email, password), "name"),
                Arguments.of("nombre de 1 caracter", registerJson("\"A\"", lastName, email, password), "name"),
                Arguments.of("nombre de 101 caracteres",
                        registerJson("\"" + "a".repeat(101) + "\"", lastName, email, password), "name"),
                Arguments.of("apellido nulo", registerJson(name, "null", email, password), "lastName")
        );
    }

    // ---------- POST /api/auth/login ----------

    @Test
    void login_whenBodyIsValid_shouldReturnToken() throws Exception {
        CredentialsEntity credentials = CredentialsEntity.builder().username("ana@test.com").build();
        when(authService.authenticate(any(), any())).thenReturn(credentials);
        when(jwtService.generateToken(credentials)).thenReturn("token-de-prueba");

        // El login no exige longitud minima: cuentas anteriores pueden tener
        // contrasenas mas cortas que la politica actual.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson("\"ana@test.com\"", "\"123456\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value("token-de-prueba"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidLogins")
    void login_whenBodyIsInvalid_shouldReturn400WithoutAuthenticating(
            String description, String body, String invalidField) throws Exception {

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$." + invalidField).exists());

        verifyNoInteractions(authService, jwtService);
    }

    static Stream<Arguments> invalidLogins() {
        return Stream.of(
                Arguments.of("usuario vacio", loginJson("\"  \"", "\"12345678\""), "username"),
                Arguments.of("usuario nulo", loginJson("null", "\"12345678\""), "username"),
                Arguments.of("contrasena vacia", loginJson("\"ana@test.com\"", "\"\""), "password"),
                Arguments.of("contrasena nula", loginJson("\"ana@test.com\"", "null"), "password")
        );
    }

    private static String registerJson(String name, String lastName, String email, String password) {
        return """
                {
                  "name": %s,
                  "lastName": %s,
                  "email": %s,
                  "password": %s,
                  "birthDate": "1990-05-20"
                }
                """.formatted(name, lastName, email, password);
    }

    private static String loginJson(String username, String password) {
        return """
                {
                  "username": %s,
                  "password": %s
                }
                """.formatted(username, password);
    }
}
