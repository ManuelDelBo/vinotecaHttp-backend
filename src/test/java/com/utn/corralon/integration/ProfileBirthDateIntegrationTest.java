package com.utn.corralon.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Mi perfil: la fecha de nacimiento se consulta y se edita SOLO desde el perfil propio
 * (GET y PUT /api/users/me). No aparece en listados ni en el detalle por id.
 */
class ProfileBirthDateIntegrationTest extends AbstractHttpIntegrationTest {

    private String email;
    private String session;

    private void customerWithBirthDate(String birthDate) throws Exception {
        email = "perfil-" + shortId() + "@test.com";
        registerCustomer(email);
        session = login(email, PASSWORD);
        jdbc.update("UPDATE users SET birth_date = ? WHERE email = ?", birthDate, email);
    }

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    private ResultActions updateProfile(String birthDateJsonValue) throws Exception {
        return mockMvc.perform(put("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"Ana\", \"lastName\": \"Lopez\", \"email\": \"" + email
                        + "\", \"birthDate\": " + birthDateJsonValue + "}"));
    }

    // ------------------------------------------------------------ consulta

    @Test
    void myProfile_returnsMyBirthDate() throws Exception {
        customerWithBirthDate("1991-03-07");

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.birthDate").value("1991-03-07"));
    }

    @Test
    void theBirthDate_isNotExposedInListsNorInTheDetailById() throws Exception {
        customerWithBirthDate("1991-03-07");
        String admin = adminToken();
        String externalId = userRepository.findByEmail(email).orElseThrow().getExternalId().toString();

        mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("birthDate"))))
                .andExpect(content().string(not(containsString("1991-03-07"))));
        mockMvc.perform(get("/api/users/" + externalId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.birthDate").doesNotExist());
    }

    // ------------------------------------------------------------ edicion

    @Test
    void editingTheBirthDate_isSaved_andPersistsOnReload() throws Exception {
        customerWithBirthDate("1991-03-07");

        updateProfile("\"1985-11-30\"")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.birthDate").value("1985-11-30"));

        assertThat(userRepository.findByEmail(email).orElseThrow().getBirthDate()).isEqualTo(LocalDate.of(1985, 11, 30));
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(jsonPath("$.birthDate").value("1985-11-30"));
    }

    @Test
    void exactly18_isAccepted_andTheDayAfterIsRejected() throws Exception {
        customerWithBirthDate("1991-03-07");

        updateProfile("\"" + LocalDate.now().minusYears(18) + "\"").andExpect(status().isOk());
        updateProfile("\"" + LocalDate.now().minusYears(18).plusDays(1) + "\"")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.birthDate").value("You must be at least 18 years old to create an account"));
    }

    @Test
    void aMinor_aFutureDate_aMissingDate_andAnInvalidDate_areRejected_andNothingChanges() throws Exception {
        customerWithBirthDate("1991-03-07");

        updateProfile("\"" + LocalDate.now().minusYears(17) + "\"").andExpect(status().isBadRequest());
        updateProfile("\"" + LocalDate.now().plusDays(1) + "\"")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.birthDate").value("Birth date cannot be in the future"));
        updateProfile("null").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.birthDate").value("Birth date is required"));
        updateProfile("\"2000-02-30\"").andExpect(status().isBadRequest());
        updateProfile("\"1899-12-31\"").andExpect(status().isBadRequest());

        assertThat(userRepository.findByEmail(email).orElseThrow().getBirthDate()).isEqualTo(LocalDate.of(1991, 3, 7));
    }

    @Test
    void theOtherProfileDataKeepsWorking_whenTheBirthDateIsSaved() throws Exception {
        customerWithBirthDate("1991-03-07");

        mockMvc.perform(put("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Maria\", \"lastName\": \"Gomez\", \"email\": \"" + email
                                + "\", \"birthDate\": \"1991-03-07\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Maria"))
                .andExpect(jsonPath("$.lastName").value("Gomez"))
                .andExpect(jsonPath("$.email").value(email));
    }
}
