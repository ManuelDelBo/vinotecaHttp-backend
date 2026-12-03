package com.utn.corralon.integration;

import com.utn.corralon.features.address.entity.AddressEntity;
import com.utn.corralon.features.address.repository.AddressRepository;
import com.utn.corralon.features.auth.CredentialsEntity;
import com.utn.corralon.features.auth.CredentialsRepository;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.cart.entity.CartEntity;
import com.utn.corralon.features.emailVerification.repository.EmailVerificationTokenRepository;
import com.utn.corralon.features.notifications.entity.NotificationEntity;
import com.utn.corralon.features.notifications.enums.NotificationType;
import com.utn.corralon.features.notifications.repository.NotificationRepository;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.enums.DeliveryType;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.payment.entity.PaymentEntity;
import com.utn.corralon.features.payment.entity.PaymentMethod;
import com.utn.corralon.features.payment.entity.PaymentStatus;
import com.utn.corralon.features.payment.repository.PaymentRepository;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.entity.UserEntity;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Eliminacion definitiva de clientes deshabilitados: borrado fisico sin historial, anonimizacion
 * con pedidos, y las reglas que la protegen (solo ADMIN, solo clientes, solo deshabilitados,
 * correo de confirmacion, sin pedidos ni pagos pendientes). Todo con MySQL real.
 */
class UserPurgeIntegrationTest extends AbstractHttpIntegrationTest {

    @Autowired
    private CredentialsRepository credentialsRepository;
    @Autowired
    private AddressRepository addressRepository;
    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private EmailVerificationTokenRepository tokenRepository;
    @Autowired
    private JdbcTemplate jdbc;

    // ------------------------------------------------------------ borrado fisico

    @Test
    void aDisabledCustomerWithoutOrders_isDeletedCompletely_andTheEmailIsFreedForANewRegistration() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerCustomer(email);
        UserEntity user = userOf(email);
        Long userId = user.getId();
        UUID externalId = user.getExternalId();

        // Datos relacionados que tambien deben desaparecer.
        createAddress(user, true);
        createAddress(user, false);
        createCart(user);
        createNotification(user);
        registerPendingCustomer(newEmail()); // otra cuenta: no debe verse afectada
        disable(admin, externalId);

        purge(admin, externalId, email)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("DELETED"));

        // Ni el usuario ni nada suyo existe (se mira con SQL: las direcciones dadas de baja no se ven por JPA).
        assertThat(userRepository.findByEmail(email)).isEmpty();
        assertThat(userRepository.findByExternalId(externalId)).isEmpty();
        assertThat(credentialsRepository.findByUsername(email)).isEmpty();
        assertThat(count("SELECT COUNT(*) FROM addresses WHERE user_id = ?", userId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM carts WHERE user_id = ?", userId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE user_id = ?", userId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM email_verification_tokens WHERE user_id = ?", userId)).isZero();

        // El correo queda libre en users.email y en credentials_entity.username: se registra de nuevo.
        assertThat(count("SELECT COUNT(*) FROM users WHERE email = ?", email)).isZero();
        assertThat(count("SELECT COUNT(*) FROM credentials_entity WHERE username = ?", email)).isZero();
        String newSession = registerCustomer(email);
        assertThat(userOf(email).getExternalId()).isNotEqualTo(externalId);
        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(newSession)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
    }

    @Test
    void theOldSessionAndPasswordOfAPurgedAccount_stopWorking() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        String session = registerCustomer(email);
        UUID externalId = userOf(email).getExternalId();
        disable(admin, externalId);

        purge(admin, externalId, email).andExpect(status().isOk());

        mockMvc.perform(get("/api/users/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aPendingNeverVerifiedAccountThatWasDisabled_canAlsoBeDeleted() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerPendingCustomer(email); // con su token de verificacion
        UUID externalId = userOf(email).getExternalId();
        disable(admin, externalId);

        purge(admin, externalId, email).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("DELETED"));

        assertThat(userRepository.findByEmail(email)).isEmpty();
    }

    // ------------------------------------------------------------ anonimizacion

    @Test
    void aDisabledCustomerWithOrders_isAnonymized_keepingTheOrdersAndPayments_andFreeingTheEmail() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerCustomer(email);
        UserEntity user = userOf(email);
        Long userId = user.getId();
        UUID externalId = user.getExternalId();
        String originalPasswordHash = user.getPassword();

        AddressEntity usedByOrder = createAddress(user, true);
        AddressEntity inactiveUsedByOrder = createAddress(user, false);
        AddressEntity unused = createAddress(user, true);
        createCart(user);
        createNotification(user);

        OrderEntity paid = createOrder(user, OrderStatus.PAID, usedByOrder);
        OrderEntity cancelled = createOrder(user, OrderStatus.CANCELLED, inactiveUsedByOrder);
        createPayment(paid, PaymentStatus.APPROVED);
        disable(admin, externalId);

        purge(admin, externalId, email)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("ANONYMIZED"));

        // users.email y credentials_entity.username quedan libres.
        assertThat(count("SELECT COUNT(*) FROM users WHERE email = ?", email)).isZero();
        assertThat(count("SELECT COUNT(*) FROM credentials_entity WHERE username = ?", email)).isZero();

        // El usuario sigue existiendo (los pedidos lo referencian) pero sin datos personales.
        UserEntity anonymized = userRepository.findById(userId).orElseThrow();
        assertThat(anonymized.getEmail()).isEqualTo("eliminado-" + externalId + "@deleted.invalid");
        assertThat(anonymized.getName()).isEqualTo("Usuario");
        assertThat(anonymized.getLastName()).isEqualTo("eliminado");
        assertThat(anonymized.getActive()).isFalse();
        assertThat(anonymized.getPassword()).isNotEqualTo(originalPasswordHash);
        // La fecha de nacimiento es un dato personal: queda el valor neutro (la columna es NOT NULL).
        assertThat(anonymized.getBirthDate()).isEqualTo(java.time.LocalDate.of(1900, 1, 1));

        transaction().executeWithoutResult(status -> {
            CredentialsEntity credentials = credentialsRepository.findByUsername(anonymized.getEmail()).orElseThrow();
            assertThat(credentials.isEnabled()).isFalse();
            assertThat(credentials.getRoles()).isEmpty();
            assertThat(credentials.getPassword()).isNotEqualTo(originalPasswordHash);
            assertThat(credentials.getRefreshToken()).isNull();
        });

        // Direcciones: la que ningun pedido usa se borro; las usadas por pedidos quedan vacias y dadas de baja.
        assertThat(count("SELECT COUNT(*) FROM addresses WHERE id = ?", unused.getId())).isZero();
        for (AddressEntity kept : new AddressEntity[]{usedByOrder, inactiveUsedByOrder}) {
            Map<String, Object> row = jdbc.queryForMap(
                    "SELECT street, street_number, floor, apartment_number, city, zip_code, active FROM addresses WHERE id = ?",
                    kept.getId());
            assertThat(row.get("street")).isEqualTo("Eliminada");
            assertThat(row.get("street_number")).isEqualTo("-");
            assertThat(row.get("floor")).isNull();
            assertThat(row.get("apartment_number")).isNull();
            assertThat(row.get("city")).isEqualTo("-");
            assertThat(row.get("zip_code")).isEqualTo("-");
            assertThat(String.valueOf(row.get("active"))).isIn("false", "0");
        }
        // Ninguna direccion del usuario conserva datos personales.
        assertThat(count("SELECT COUNT(*) FROM addresses WHERE user_id = ? AND (street <> 'Eliminada' OR city <> '-')", userId))
                .isZero();

        // Pedidos y pagos: intactos, con su snapshot de entrega.
        assertThat(count("SELECT COUNT(*) FROM orders WHERE user_id = ?", userId)).isEqualTo(2);
        Map<String, Object> paidRow = jdbc.queryForMap(
                "SELECT status, total, delivery_street, delivery_city FROM orders WHERE id = ?", paid.getId());
        assertThat(paidRow.get("status")).isEqualTo("PAID");
        assertThat(((BigDecimal) paidRow.get("total"))).isEqualByComparingTo("1500.00");
        assertThat(paidRow.get("delivery_street")).isEqualTo("Calle Falsa");
        assertThat(count("SELECT COUNT(*) FROM orders WHERE id = ? AND status = 'CANCELLED'", cancelled.getId())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM payments WHERE order_id = ? AND status = 'APPROVED'", paid.getId())).isEqualTo(1);

        // Datos que no se conservan.
        assertThat(count("SELECT COUNT(*) FROM carts WHERE user_id = ?", userId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM notifications WHERE user_id = ?", userId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM email_verification_tokens WHERE user_id = ?", userId)).isZero();

        // La cuenta anonimizada no aparece en los listados, no se puede reactivar y no inicia sesion.
        mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("@deleted.invalid"))));
        mockMvc.perform(get("/api/users/inactive").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("@deleted.invalid"))));
        mockMvc.perform(patch("/api/users/{id}/activate", externalId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(email, PASSWORD)))
                .andExpect(status().isUnauthorized());

        // Y el correo original se puede registrar de nuevo: una cuenta nueva, independiente del historial.
        registerCustomer(email);
        assertThat(userOf(email).getExternalId()).isNotEqualTo(externalId);
        assertThat(count("SELECT COUNT(*) FROM orders WHERE user_id = ?", userOf(email).getId())).isZero();
    }

    @Test
    void anonymizingRemovesTheCoordinatesFromAddressesAndOrders_butKeepsTheRestOfTheDelivery() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerCustomer(email);
        UserEntity user = userOf(email);
        String otherEmail = newEmail();
        registerCustomer(otherEmail);
        UserEntity other = userOf(otherEmail);

        AddressEntity address = createAddress(user, true);
        OrderEntity order = createOrder(user, OrderStatus.CANCELLED, address);
        OrderEntity otherOrder = createOrder(other, OrderStatus.CANCELLED, createAddress(other, true));
        jdbc.update("UPDATE addresses SET province = 'Santa Fe', country_code = 'AR', latitude = -32.9, longitude = -60.6, "
                + "location_confirmed_at = NOW() WHERE user_id IN (?, ?)", user.getId(), other.getId());
        jdbc.update("UPDATE orders SET delivery_province = 'Santa Fe', delivery_country_code = 'AR', "
                + "delivery_latitude = -32.9, delivery_longitude = -60.6 WHERE id IN (?, ?)", order.getId(), otherOrder.getId());
        disable(admin, user.getExternalId());

        purge(admin, user.getExternalId(), email).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("ANONYMIZED"));

        assertThat(count("SELECT COUNT(*) FROM addresses WHERE user_id = ? AND (province IS NOT NULL OR country_code IS NOT NULL "
                + "OR latitude IS NOT NULL OR longitude IS NOT NULL OR location_confirmed_at IS NOT NULL)", user.getId())).isZero();
        Map<String, Object> row = jdbc.queryForMap("SELECT delivery_street, delivery_province, delivery_country_code, "
                + "delivery_latitude, delivery_longitude FROM orders WHERE id = ?", order.getId());
        assertThat(row.get("delivery_latitude")).isNull();
        assertThat(row.get("delivery_longitude")).isNull();
        assertThat(row.get("delivery_street")).isEqualTo("Calle Falsa");
        assertThat(row.get("delivery_province")).isEqualTo("Santa Fe");
        assertThat(row.get("delivery_country_code")).isEqualTo("AR");

        // Los datos de otro cliente no se tocan.
        assertThat(count("SELECT COUNT(*) FROM addresses WHERE user_id = ? AND latitude IS NOT NULL", other.getId())).isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM orders WHERE id = ? AND delivery_latitude IS NOT NULL", otherOrder.getId()))
                .isEqualTo(1);
    }

    // ------------------------------------------------------------ reglas de rechazo

    @Test
    void anEnabledUser_cannotBeDeleted() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerCustomer(email);
        UUID externalId = userOf(email).getExternalId();

        purge(admin, externalId, email)
                .andExpect(status().isConflict())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("deshabilitadas")));

        assertThat(userRepository.findByEmail(email)).isPresent();
        assertThat(userOf(email).getActive()).isTrue();
    }

    @Test
    void onlyAnAdmin_canDelete_customersAndEmployeesAndAnonymousCallersAreRejected() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerCustomer(email);
        UUID externalId = userOf(email).getExternalId();
        disable(admin, externalId);

        String customerSession = registerCustomer();
        String employeeSession = staffSession(Roles.ROLE_EMPLOYEE);

        purge(customerSession, externalId, email).andExpect(status().isForbidden());
        purge(employeeSession, externalId, email).andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/users/{id}/permanent", externalId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmEmail\": \"" + email + "\"}"))
                .andExpect(status().isUnauthorized());

        // Nada cambio.
        assertThat(userRepository.findByEmail(email)).isPresent();
    }

    @Test
    void theConfirmationEmailMustMatchExactly_orNothingIsDeleted() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerCustomer(email);
        UUID externalId = userOf(email).getExternalId();
        disable(admin, externalId);

        purge(admin, externalId, newEmail()).andExpect(status().isBadRequest());
        purge(admin, externalId, "").andExpect(status().isBadRequest());
        mockMvc.perform(delete("/api/users/{id}/permanent", externalId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());

        assertThat(userRepository.findByEmail(email)).isPresent();

        // Mayusculas y espacios alrededor no cambian de que cuenta se trata.
        purge(admin, externalId, "  " + email.toUpperCase() + " ").andExpect(status().isOk());
    }

    @Test
    void administrativeAccounts_cannotBeDeleted_evenWhenDisabled() throws Exception {
        String admin = adminToken();

        String employeeEmail = newEmail();
        UUID employeeId = userService.create(staff(employeeEmail, Roles.ROLE_EMPLOYEE)).getExternalId();
        String otherAdminEmail = newEmail();
        UUID otherAdminId = userService.create(staff(otherAdminEmail, Roles.ROLE_ADMIN)).getExternalId();

        disable(admin, employeeId);
        disable(admin, otherAdminId);

        purge(admin, employeeId, employeeEmail)
                .andExpect(status().isConflict())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("administrativas")));
        purge(admin, otherAdminId, otherAdminEmail).andExpect(status().isConflict());

        assertThat(userRepository.findByEmail(employeeEmail)).isPresent();
        assertThat(userRepository.findByEmail(otherAdminEmail)).isPresent();
    }

    @Test
    void anAdminCannotDeleteTheirOwnAccount() throws Exception {
        String adminEmail = newEmail();
        UUID adminId = userService.create(staff(adminEmail, Roles.ROLE_ADMIN)).getExternalId();
        String adminSession = login(adminEmail, PASSWORD);

        purge(adminSession, adminId, adminEmail)
                .andExpect(status().isConflict())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("tu propia cuenta")));

        assertThat(userRepository.findByEmail(adminEmail)).isPresent();
    }

    @Test
    void aCustomerWithAPendingPaymentOrder_isRejected_andNothingIsTouched() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerCustomer(email);
        UserEntity user = userOf(email);
        AddressEntity address = createAddress(user, true);
        createOrder(user, OrderStatus.PENDING_PAYMENT, address);
        disable(admin, user.getExternalId());

        purge(admin, user.getExternalId(), email)
                .andExpect(status().isConflict())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("pendientes de resolución")));

        assertThat(userRepository.findByEmail(email)).isPresent();
        assertThat(count("SELECT COUNT(*) FROM addresses WHERE user_id = ? AND street = 'Calle Falsa'", user.getId()))
                .isEqualTo(1);
    }

    @Test
    void aCustomerWithAPendingPayment_isRejected() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerCustomer(email);
        UserEntity user = userOf(email);
        OrderEntity order = createOrder(user, OrderStatus.PAID, createAddress(user, true));
        createPayment(order, PaymentStatus.PENDING);
        disable(admin, user.getExternalId());

        purge(admin, user.getExternalId(), email).andExpect(status().isConflict());

        assertThat(userRepository.findByEmail(email)).isPresent();
    }

    @Test
    void anUnknownOrAlreadyDeletedUser_isNotFound() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerCustomer(email);
        UUID externalId = userOf(email).getExternalId();
        disable(admin, externalId);

        purge(admin, UUID.randomUUID(), email).andExpect(status().isNotFound());

        purge(admin, externalId, email).andExpect(status().isOk());
        // Segunda vez: ya no existe.
        purge(admin, externalId, email).andExpect(status().isNotFound());
    }

    @Test
    void anAlreadyAnonymizedAccount_cannotBeProcessedAgain() throws Exception {
        String admin = adminToken();
        String email = newEmail();
        registerCustomer(email);
        UserEntity user = userOf(email);
        createOrder(user, OrderStatus.CANCELLED, createAddress(user, true));
        disable(admin, user.getExternalId());
        purge(admin, user.getExternalId(), email).andExpect(status().isOk());

        purge(admin, user.getExternalId(), email).andExpect(status().isNotFound());
        purge(admin, user.getExternalId(), "eliminado-" + user.getExternalId() + "@deleted.invalid")
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------ ayudas

    private ResultActions purge(String token, UUID externalId, String confirmEmail) throws Exception {
        return mockMvc.perform(delete("/api/users/{id}/permanent", externalId)
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmEmail\": \"" + confirmEmail + "\"}"));
    }

    private void disable(String adminToken, UUID externalId) throws Exception {
        mockMvc.perform(delete("/api/users/{id}", externalId).header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNoContent());
    }

    private UserEntity userOf(String email) {
        return userRepository.findByEmail(email).orElseThrow();
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }

    private static String newEmail() {
        return "purga-" + shortId() + "@test.com";
    }

    private static UserRequestDTO staff(String email, Roles role) {
        return UserRequestDTO.builder().birthDate(java.time.LocalDate.now().minusYears(30))
                .email(email).name("Staff").lastName("Test").password(PASSWORD).role(role).build();
    }

    private String staffSession(Roles role) throws Exception {
        String email = newEmail();
        userService.create(staff(email, role));
        return login(email, PASSWORD);
    }

    private AddressEntity createAddress(UserEntity user, boolean active) {
        return transaction().execute(status -> addressRepository.save(AddressEntity.builder()
                .street("Calle Falsa")
                .streetNumber("123")
                .floor("4")
                .apartmentNumber("B")
                .city("Rosario")
                .zipCode("2000")
                .active(active)
                .user(user)
                .build()));
    }

    private void createCart(UserEntity user) {
        transaction().executeWithoutResult(status -> cartRepository.save(CartEntity.builder()
                .user(user)
                .cartItems(new ArrayList<>())
                .build()));
    }

    private void createNotification(UserEntity user) {
        transaction().executeWithoutResult(status -> notificationRepository.save(NotificationEntity.builder()
                .user(user)
                .message("Mensaje con datos personales")
                .createdAt(LocalDateTime.now())
                .read(false)
                .type(NotificationType.USER_REGISTRATION)
                .build()));
    }

    private OrderEntity createOrder(UserEntity user, OrderStatus orderStatus, AddressEntity address) {
        return transaction().execute(status -> orderRepository.save(OrderEntity.builder()
                .user(user)
                .address(address)
                .status(orderStatus)
                .total(new BigDecimal("1500.00"))
                .createdAt(LocalDateTime.now())
                .deliveryType(DeliveryType.DELIVERY)
                .deliveryStreet("Calle Falsa")
                .deliveryStreetNumber("123")
                .deliveryCity("Rosario")
                .deliveryZipCode("2000")
                .items(new ArrayList<>())
                .build()));
    }

    private void createPayment(OrderEntity order, PaymentStatus paymentStatus) {
        transaction().executeWithoutResult(status -> paymentRepository.save(PaymentEntity.builder()
                .order(order)
                .paymentMethod(PaymentMethod.CASH)
                .amount(new BigDecimal("1500.00"))
                .paymentStatus(paymentStatus)
                .createdAt(LocalDateTime.now())
                .build()));
    }
}
