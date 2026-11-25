package com.utn.corralon.integration;

import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Fecha de nacimiento en el registro: obligatoria, no futura y de una persona de al menos 18 anios
 * (dia y mes incluidos). La validan el backend y el frontend.
 */
class RegistrationBirthDateIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    // ------------------------------------------------------------ mayoria de edad

    @Test
    void aSeventeenYearOld_cannotRegister_andNoAccountIsCreated() throws Exception {
        String email = newEmail();
        LocalDate seventeen = LocalDate.now().minusYears(18).plusDays(1); // cumple 18 manana

        register(email, "\"" + seventeen + "\"")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.birthDate").value("You must be at least 18 years old to create an account"));

        assertThat(userRepository.findByEmail(email)).isEmpty();
    }

    @Test
    void aPersonWhoTurnsExactly18Today_canRegister() throws Exception {
        String email = newEmail();
        LocalDate exactly18 = LocalDate.now().minusYears(18);

        register(email, "\"" + exactly18 + "\"").andExpect(status().isCreated());

        assertThat(userRepository.findByEmail(email).orElseThrow().getBirthDate()).isEqualTo(exactly18);
    }

    @Test
    void anAdult_canRegister_andTheDateIsStored() throws Exception {
        String email = newEmail();

        register(email, "\"1985-11-30\"").andExpect(status().isCreated());

        assertThat(userRepository.findByEmail(email).orElseThrow().getBirthDate()).isEqualTo(LocalDate.of(1985, 11, 30));
    }

    @Test
    void theDayAfterTurning18_stillWorks_andTheDayBeforeDoesNot() throws Exception {
        register(newEmail(), "\"" + LocalDate.now().minusYears(18).minusDays(1) + "\"").andExpect(status().isCreated());
        register(newEmail(), "\"" + LocalDate.now().minusYears(18).plusDays(1) + "\"").andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------ fechas que no sirven

    @Test
    void aFutureDate_isRejected() throws Exception {
        register(newEmail(), "\"" + LocalDate.now().plusDays(1) + "\"")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.birthDate").value("Birth date cannot be in the future"));
        register(newEmail(), "\"" + LocalDate.now().plusYears(20) + "\"").andExpect(status().isBadRequest());
    }

    @Test
    void aMissingBirthDate_isRejected() throws Exception {
        String email = newEmail();

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Ana\", \"lastName\": \"Lopez\", \"email\": \"" + email
                                + "\", \"password\": \"" + PASSWORD + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.birthDate").value("Birth date is required"));

        register(email, "null").andExpect(status().isBadRequest());
        register(email, "\"\"").andExpect(status().isBadRequest());
        assertThat(userRepository.findByEmail(email)).isEmpty();
    }

    @Test
    void anInvalidDate_isRejected() throws Exception {
        for (String invalid : new String[]{"\"2000-13-45\"", "\"2001-02-30\"", "\"no-es-una-fecha\"", "\"31/12/1990\"", "true"}) {
            register(newEmail(), invalid).andExpect(status().isBadRequest());
        }
    }

    @Test
    void aDateBefore1900_isRejected() throws Exception {
        register(newEmail(), "\"1899-12-31\"").andExpect(status().isBadRequest());
        register(newEmail(), "\"0001-01-01\"").andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------ el resto del registro sigue igual

    @Test
    void theRegistrationResponse_doesNotReturnTheBirthDate_andStillWorksAsBefore() throws Exception {
        String email = newEmail();

        register(email, "\"1990-05-20\"")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.emailVerificationRequired").value(true))
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.birthDate").doesNotExist());
    }

    @Test
    void registeringAgainAPendingAccount_updatesItsBirthDate() throws Exception {
        String email = newEmail();
        register(email, "\"1990-05-20\"").andExpect(status().isCreated());

        register(email, "\"1975-01-02\"").andExpect(status().isCreated());

        assertThat(userRepository.findByEmail(email).orElseThrow().getBirthDate()).isEqualTo(LocalDate.of(1975, 1, 2));
    }

    @Test
    void aMinorCannotReplaceAnExistingPendingAccount() throws Exception {
        String email = newEmail();
        register(email, "\"1990-05-20\"").andExpect(status().isCreated());

        register(email, "\"" + LocalDate.now().minusYears(10) + "\"").andExpect(status().isBadRequest());

        assertThat(userRepository.findByEmail(email).orElseThrow().getBirthDate()).isEqualTo(LocalDate.of(1990, 5, 20));
    }

    // ------------------------------------------------------------ alta por un administrador

    @Test
    void anAdministratorCreatingAnAccount_alsoProvidesAnAdultBirthDate() throws Exception {
        String admin = adminToken();
        String email = newEmail();

        String body = """
                {"name": "Staff", "lastName": "Test", "email": "%s", "password": "clave12345", "role": "ROLE_EMPLOYEE"%s}
                """;

        // Sin fecha, o de un menor: rechazado.
        mockMvc.perform(post("/api/users").header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted(email, "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.birthDate").value("Birth date is required"));
        mockMvc.perform(post("/api/users").header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(email, ", \"birthDate\": \"" + LocalDate.now().minusYears(17) + "\"")))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/users").header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body.formatted(email, ", \"birthDate\": \"1988-03-04\"")))
                .andExpect(status().isCreated());
        assertThat(userRepository.findByEmail(email).orElseThrow().getBirthDate()).isEqualTo(LocalDate.of(1988, 3, 4));
    }

    // ------------------------------------------------------------ usuarios existentes despues de la migracion

    @Test
    void existingUsersBackfilledWithExactly18Years_keepWorkingNormally() throws Exception {
        // La migracion V4_01 deja a todos con la misma fecha: hoy menos 18 anios.
        String email = newEmail();
        String admin = adminToken();
        registerCustomer(email);
        jdbc.update("UPDATE users SET birth_date = DATE_SUB(CURDATE(), INTERVAL 18 YEAR) WHERE email = ?", email);
        String staffEmail = newEmail();
        userService.create(UserRequestDTO.builder().birthDate(LocalDate.now().minusYears(30))
                .email(staffEmail).name("Staff").lastName("Test").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build());
        jdbc.update("UPDATE users SET birth_date = DATE_SUB(CURDATE(), INTERVAL 18 YEAR) WHERE email = ?", staffEmail);

        // Ingresa, usa su perfil, cambia datos y contrasena, y la administracion lo sigue listando.
        String session = login(email, PASSWORD);
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(jsonPath("$.birthDate").value(LocalDate.now().minusYears(18).toString()));
        mockMvc.perform(put("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Ana María\", \"lastName\": \"Lopez\", \"email\": \"" + email + "\", \"birthDate\": \"1990-05-20\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/users/me/password").header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\": \"" + PASSWORD + "\", \"newPassword\": \"otra-clave-segura-2\"}"))
                .andExpect(status().isNoContent());
        login(email, "otra-clave-segura-2");
        login(staffEmail, PASSWORD);
        mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(email)));

        // Al editar el perfil se guarda la fecha enviada (la ficticia de la migracion se puede corregir).
        UserEntity stored = userRepository.findByEmail(email).orElseThrow();
        assertThat(stored.getBirthDate()).isEqualTo(LocalDate.of(1990, 5, 20));
        assertThat(stored.getName()).isEqualTo("Ana María");
    }

    // ------------------------------------------------------------ ayudas

    private ResultActions register(String email, String birthDateJsonValue) throws Exception {
        return mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Ana\", \"lastName\": \"Lopez\", \"email\": \"" + email
                        + "\", \"password\": \"" + PASSWORD + "\", \"birthDate\": " + birthDateJsonValue + "}"));
    }

    private static String newEmail() {
        return "edad-" + shortId() + "@test.com";
    }
}
