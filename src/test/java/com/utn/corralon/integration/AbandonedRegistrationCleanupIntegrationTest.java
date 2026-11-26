package com.utn.corralon.integration;

import com.utn.corralon.features.address.entity.AddressEntity;
import com.utn.corralon.features.address.repository.AddressRepository;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.cart.entity.CartEntity;
import com.utn.corralon.features.notifications.entity.NotificationEntity;
import com.utn.corralon.features.notifications.enums.NotificationType;
import com.utn.corralon.features.notifications.repository.NotificationRepository;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.enums.DeliveryType;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.service.AbandonedRegistrationCleanupService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Limpieza automatica de registros abandonados: a los 7 dias sin confirmar el correo se borra la cuenta
 * pendiente (y se libera el correo); el vencimiento del enlace a las 24 horas NO la borra.
 *
 * Se llama al servicio directamente (el proceso programado esta apagado en las pruebas) con cuentas
 * a las que se les retrocede la fecha de registro.
 */
class AbandonedRegistrationCleanupIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private AbandonedRegistrationCleanupService cleanup;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private AddressRepository addressRepository;
    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private OrderRepository orderRepository;

    // ------------------------------------------------------------ lo que se borra

    @Test
    void aPendingCustomerAfterSevenDays_isDeleted_withEverythingOfItsOwn_andTheEmailIsFree() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        Long userId = userId(email);
        ageRegistration(email, 8);

        assertThat(count("SELECT COUNT(*) FROM email_verification_tokens WHERE user_id = ?", userId)).isPositive();
        assertThat(count("SELECT COUNT(*) FROM credentials_roles WHERE credential_id = "
                + "(SELECT id FROM credentials_entity WHERE username = ?)", email)).isPositive();

        cleanup.cleanup(LocalDateTime.now());

        // users.email y credentials_entity.username quedan libres; credenciales, roles y tokens se van con la cuenta.
        assertThat(count("SELECT COUNT(*) FROM users WHERE email = ?", email)).isZero();
        assertThat(count("SELECT COUNT(*) FROM credentials_entity WHERE username = ?", email)).isZero();
        assertThat(count("SELECT COUNT(*) FROM email_verification_tokens WHERE user_id = ?", userId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM credentials_roles cr LEFT JOIN credentials_entity c ON c.id = cr.credential_id "
                + "WHERE c.id IS NULL")).isZero();

        // Se puede registrar de nuevo con el mismo correo (cuenta nueva, pendiente).
        registerPendingCustomer(email);
        assertThat(userRepository.findByEmail(email)).isPresent();
        assertThat(userRepository.findByEmail(email).orElseThrow().getEmailVerifiedAt()).isNull();
    }

    @Test
    void theCleanupSendsNoEmails() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        ageRegistration(email, 8);
        clearInvocations(emailService);

        int removed = cleanup.cleanup(LocalDateTime.now());

        assertThat(removed).isGreaterThanOrEqualTo(1);
        verifyNoInteractions(emailService);
    }

    // ------------------------------------------------------------ lo que NO se borra

    @Test
    void anExpiredLinkDoesNotDeleteTheAccount_itCanLogInNeverButAskForANewLinkBeforeSevenDays() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        ageRegistration(email, 2); // pasaron mas de 24 horas
        expireLinks(email);

        cleanup.cleanup(LocalDateTime.now());

        assertThat(userRepository.findByEmail(email)).isPresent();

        // Sigue sin poder iniciar sesion (pendiente)...
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));

        // ...y puede pedir un enlace nuevo: se genera un token vigente.
        clearInvocations(emailService);
        mockMvc.perform(post("/api/auth/resend-verification")
                        .with(request -> {
                            request.setRemoteAddr("198.51.100." + (1 + (int) (Math.random() * 200)));
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"" + email + "\"}"))
                .andExpect(status().isOk());
        assertThat(count("SELECT COUNT(*) FROM email_verification_tokens WHERE user_id = ? AND used_at IS NULL "
                + "AND expires_at > NOW(6)", userId(email))).isEqualTo(1);
    }

    @Test
    void aPendingCustomerBeforeSevenDays_isKept() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        ageRegistration(email, 6);

        cleanup.cleanup(LocalDateTime.now());

        assertThat(userRepository.findByEmail(email)).isPresent();
    }

    @Test
    void aVerifiedCustomer_isNeverDeleted_howeverOldTheRegistration() throws Exception {
        String email = newEmail();
        registerCustomer(email);
        ageRegistration(email, 400);

        cleanup.cleanup(LocalDateTime.now());

        assertThat(userRepository.findByEmail(email)).isPresent();
        assertThat(count("SELECT COUNT(*) FROM credentials_entity WHERE username = ?", email)).isEqualTo(1);
    }

    @Test
    void aCustomerWhoConfirmsJustBeforeTheCleanup_isKept() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        ageRegistration(email, 8);
        markEmailVerified(email); // confirmo en el ultimo momento

        cleanup.cleanup(LocalDateTime.now());

        assertThat(userRepository.findByEmail(email)).isPresent();
    }

    @Test
    void aDisabledPendingAccount_isLeftAlone() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        ageRegistration(email, 8);
        jdbc.update("UPDATE users SET active = 0 WHERE email = ?", email);

        cleanup.cleanup(LocalDateTime.now());

        assertThat(userRepository.findByEmail(email)).isPresent();
    }

    @Test
    void aStaffAccountWithoutVerification_isNeverDeleted() throws Exception {
        String email = newEmail();
        userService.create(UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(email).name("Staff").lastName("Test").password(PASSWORD).role(Roles.ROLE_EMPLOYEE).build());
        jdbc.update("UPDATE users SET email_verified_at = NULL, created_at = ? WHERE email = ?",
                LocalDateTime.now().minusDays(30), email);

        cleanup.cleanup(LocalDateTime.now());

        assertThat(userRepository.findByEmail(email)).isPresent();
    }

    @Test
    void anAbandonedAccountWithRelatedData_isNotForced_andNothingCommercialIsTouched() throws Exception {
        String withOrder = newEmail();
        String withAddress = newEmail();
        String withCart = newEmail();
        String withNotification = newEmail();
        for (String email : List.of(withOrder, withAddress, withCart, withNotification)) {
            registerPendingCustomer(email);
        }

        UserEntity orderOwner = userRepository.findByEmail(withOrder).orElseThrow();
        Long orderId = transaction().execute(status -> orderRepository.save(OrderEntity.builder()
                .user(orderOwner)
                .status(OrderStatus.CANCELLED)
                .total(new BigDecimal("900.00"))
                .createdAt(LocalDateTime.now())
                .deliveryType(DeliveryType.PICKUP)
                .items(new ArrayList<>())
                .build()).getId());

        UserEntity addressOwner = userRepository.findByEmail(withAddress).orElseThrow();
        transaction().executeWithoutResult(status -> addressRepository.save(AddressEntity.builder()
                .street("Calle").streetNumber("1").city("Rosario").zipCode("2000").active(true).user(addressOwner).build()));

        UserEntity cartOwner = userRepository.findByEmail(withCart).orElseThrow();
        transaction().executeWithoutResult(status -> cartRepository.save(CartEntity.builder()
                .user(cartOwner).cartItems(new ArrayList<>()).build()));

        UserEntity notificationOwner = userRepository.findByEmail(withNotification).orElseThrow();
        transaction().executeWithoutResult(status -> notificationRepository.save(NotificationEntity.builder()
                .user(notificationOwner).message("m").createdAt(LocalDateTime.now()).read(false)
                .type(NotificationType.USER_REGISTRATION).build()));

        for (String email : List.of(withOrder, withAddress, withCart, withNotification)) {
            ageRegistration(email, 10);
        }

        cleanup.cleanup(LocalDateTime.now());

        // No se fuerza el borrado: las cuatro cuentas siguen, y el pedido tambien.
        for (String email : List.of(withOrder, withAddress, withCart, withNotification)) {
            assertThat(userRepository.findByEmail(email)).as(email).isPresent();
        }
        assertThat(count("SELECT COUNT(*) FROM orders WHERE id = ? AND total = 900.00", orderId)).isEqualTo(1);
    }

    @Test
    void reRegisteringAnAbandonedPendingAccount_restartsTheSevenDayClock() throws Exception {
        String email = newEmail();
        registerPendingCustomer(email);
        ageRegistration(email, 8);

        // Antes de que corra la limpieza, la misma persona se vuelve a registrar con ese correo.
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\": \"Ana\", \"lastName\": \"Lopez\", \"email\": \"" + email
                                + "\", \"password\": \"" + PASSWORD + "\", \"birthDate\": \"1990-05-20\"}"))
                .andExpect(status().isCreated());

        cleanup.cleanup(LocalDateTime.now());

        assertThat(userRepository.findByEmail(email)).isPresent();
    }

    // ------------------------------------------------------------ concurrencia

    @Test
    void twoSimultaneousCleanups_deleteEachAccountOnce_withoutErrors() throws Exception {
        List<String> emails = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            String email = newEmail();
            registerPendingCustomer(email);
            ageRegistration(email, 9);
            emails.add(email);
        }

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            Callable<Integer> task = () -> {
                start.await();
                return cleanup.cleanup(LocalDateTime.now());
            };
            futures.add(pool.submit(task));
        }
        start.countDown();

        int removed = 0;
        for (Future<Integer> future : futures) {
            removed += future.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        // Cada cuenta la borra una sola de las dos corridas (la otra la ve ya borrada).
        assertThat(removed).isGreaterThanOrEqualTo(4);
        for (String email : emails) {
            assertThat(userRepository.findByEmail(email)).as(email).isEmpty();
        }
    }

    // ------------------------------------------------------------ ayudas

    private Long userId(String email) {
        return userRepository.findByEmail(email).orElseThrow().getId();
    }

    private void ageRegistration(String email, int days) {
        jdbc.update("UPDATE users SET created_at = ? WHERE email = ?", LocalDateTime.now().minusDays(days), email);
    }

    private void expireLinks(String email) {
        jdbc.update("UPDATE email_verification_tokens SET expires_at = ? WHERE user_id = "
                + "(SELECT id FROM users WHERE email = ?)", LocalDateTime.now().minusMinutes(1), email);
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private static String newEmail() {
        return "abandono-" + shortId() + "@test.com";
    }
}
