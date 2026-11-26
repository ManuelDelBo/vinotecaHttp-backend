package com.utn.corralon.integration;

import com.jayway.jsonpath.JsonPath;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Estado de verificacion de los clientes (VERIFIED / PENDING / LINK_EXPIRED) y totales de la gestion
 * de usuarios: la tarjeta «Clientes» cuenta SOLO los verificados, y lo calcula el backend.
 *
 * La base se comparte entre las clases de prueba, asi que los totales se comparan por diferencia
 * (antes y despues de crear las cuentas de cada prueba).
 */
class UserVerificationStatusIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void theCustomersCard_countsOnlyVerifiedCustomers_pendingAndExpiredAreReportedApart() throws Exception {
        String admin = adminToken();
        Summary before = summary(admin);

        String verified = newEmail();
        registerCustomer(verified);                       // verificado
        String pending = newEmail();
        registerPendingCustomer(pending);                 // enlace vigente
        String expired = newEmail();
        registerPendingCustomer(expired);
        expireLinks(expired);                             // enlace vencido (pasaron las 24 horas)

        Summary after = summary(admin);

        assertThat(after.verifiedCustomers - before.verifiedCustomers).isEqualTo(1);
        assertThat(after.pendingCustomers - before.pendingCustomers).isEqualTo(1);
        assertThat(after.expiredCustomers - before.expiredCustomers).isEqualTo(1);
        // Los otros totales no cambian.
        assertThat(after.administrators).isEqualTo(before.administrators);
        assertThat(after.employees).isEqualTo(before.employees);
    }

    @Test
    void theTotalsAreConsistentWithTheCustomerListing() throws Exception {
        String admin = adminToken();
        registerCustomer(newEmail());
        registerPendingCustomer(newEmail());
        String expired = newEmail();
        registerPendingCustomer(expired);
        expireLinks(expired);

        Summary summary = summary(admin);
        List<Map<String, Object>> customers = listing(admin).stream()
                .filter(user -> ((List<?>) user.get("roles")).contains("ROLE_CUSTOMER"))
                .toList();

        long verified = customers.stream().filter(user -> "VERIFIED".equals(user.get("verificationStatus"))).count();
        long pending = customers.stream().filter(user -> "PENDING".equals(user.get("verificationStatus"))).count();
        long expiredCount = customers.stream().filter(user -> "LINK_EXPIRED".equals(user.get("verificationStatus"))).count();

        assertThat(summary.verifiedCustomers).isEqualTo(verified);
        assertThat(summary.pendingCustomers).isEqualTo(pending);
        assertThat(summary.expiredCustomers).isEqualTo(expiredCount);
        // Ningun cliente del listado queda sin estado.
        assertThat(customers).allSatisfy(user -> assertThat(user.get("verificationStatus")).isNotNull());
    }

    @Test
    void eachCustomerIsListedWithItsOwnStatus() throws Exception {
        String admin = adminToken();
        String verified = newEmail();
        registerCustomer(verified);
        String pending = newEmail();
        registerPendingCustomer(pending);
        String expired = newEmail();
        registerPendingCustomer(expired);
        expireLinks(expired);

        List<Map<String, Object>> users = listing(admin);

        assertThat(statusOf(users, verified)).isEqualTo("VERIFIED");
        assertThat(statusOf(users, pending)).isEqualTo("PENDING");
        assertThat(statusOf(users, expired)).isEqualTo("LINK_EXPIRED");
    }

    @Test
    void whenAPendingCustomerConfirms_itMovesFromPendingToVerified() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerPendingCustomer(email);
        Summary before = summary(admin);

        markEmailVerified(email);

        Summary after = summary(admin);
        assertThat(after.verifiedCustomers - before.verifiedCustomers).isEqualTo(1);
        assertThat(after.pendingCustomers - before.pendingCustomers).isEqualTo(-1);
        assertThat(statusOf(listing(admin), email)).isEqualTo("VERIFIED");
    }

    @Test
    void aVerifiedCustomerWithAnEmailChangePending_staysVerified() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        String session = registerCustomer(email);
        Summary before = summary(admin);

        // El enlace del cambio de correo no convierte a un cliente verificado en pendiente.
        mockMvc.perform(put("/api/users/me")
                        .header(HttpHeaders.AUTHORIZATION, bearer(session))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Ana\", \"lastName\": \"Lopez\", \"email\": \"" + newEmail() + "\", \"birthDate\": \"1990-05-20\"}"))
                .andExpect(status().isOk());

        Summary after = summary(admin);
        assertThat(after.verifiedCustomers).isEqualTo(before.verifiedCustomers);
        assertThat(after.pendingCustomers).isEqualTo(before.pendingCustomers);
        assertThat(statusOf(listing(admin), email)).isEqualTo("VERIFIED");
    }

    @Test
    void disabledCustomersAreNotCounted_andAdministratorsAndEmployeesStillAre() throws Exception {
        String admin = adminToken();
        Summary before = summary(admin);

        String customer = newEmail();
        registerCustomer(customer);
        userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(newEmail()).name("Staff").lastName("Test").password(PASSWORD).role(Roles.ROLE_ADMIN).build());
        userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(newEmail()).name("Staff").lastName("Test").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build());

        Summary withNew = summary(admin);
        assertThat(withNew.administrators - before.administrators).isEqualTo(1);
        assertThat(withNew.employees - before.employees).isEqualTo(1);
        assertThat(withNew.verifiedCustomers - before.verifiedCustomers).isEqualTo(1);

        // Deshabilitar al cliente lo saca del total, como antes.
        mockMvc.perform(delete("/api/users/{id}", userRepository.findByEmail(customer).orElseThrow().getExternalId())
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNoContent());

        assertThat(summary(admin).verifiedCustomers).isEqualTo(before.verifiedCustomers);
    }

    @Test
    void administratorsAndEmployeesCreatedByAdministrationAreVerified() throws Exception {
        String admin = adminToken();
        String staff = newEmail();
        userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(staff).name("Staff").lastName("Test").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build());

        assertThat(statusOf(listing(admin), staff)).isEqualTo("VERIFIED");
    }

    @Test
    void theSummaryNeedsTheUserListPermission() throws Exception {
        mockMvc.perform(get("/api/users/summary")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/users/summary").header(HttpHeaders.AUTHORIZATION, bearer(registerCustomer())))
                .andExpect(status().isForbidden());
    }

    // ------------------------------------------------------------ ayudas

    private record Summary(long administrators, long employees, long verifiedCustomers,
                           long pendingCustomers, long expiredCustomers) {
    }

    private Summary summary(String token) throws Exception {
        String body = mockMvc.perform(get("/api/users/summary").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        return new Summary(
                ((Number) JsonPath.read(body, "$.administrators")).longValue(),
                ((Number) JsonPath.read(body, "$.employees")).longValue(),
                ((Number) JsonPath.read(body, "$.verifiedCustomers")).longValue(),
                ((Number) JsonPath.read(body, "$.pendingCustomers")).longValue(),
                ((Number) JsonPath.read(body, "$.expiredCustomers")).longValue());
    }

    private List<Map<String, Object>> listing(String token) throws Exception {
        String body = mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$");
    }

    private static Object statusOf(List<Map<String, Object>> users, String email) {
        return users.stream()
                .filter(user -> email.equals(user.get("email")))
                .findFirst().orElseThrow()
                .get("verificationStatus");
    }

    /** Simula que pasaron las 24 horas: el enlace deja de ser valido pero la cuenta sigue. */
    private void expireLinks(String email) {
        jdbc.update("UPDATE email_verification_tokens SET expires_at = ? WHERE user_id = "
                + "(SELECT id FROM users WHERE email = ?)", LocalDateTime.now().minusMinutes(1), email);
    }

    private static String newEmail() {
        return "estado-" + shortId() + "@test.com";
    }
}
