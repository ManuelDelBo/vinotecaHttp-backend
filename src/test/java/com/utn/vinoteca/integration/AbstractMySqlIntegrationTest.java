package com.utn.vinoteca.integration;

import static org.assertj.core.api.Assertions.assertThat;
import com.utn.vinoteca.features.payment.service.IPaymentService;
import com.utn.vinoteca.features.payment.entity.PaymentResolution;
import com.utn.vinoteca.features.brand.entity.BrandEntity;
import com.utn.vinoteca.features.brand.repository.BrandRepository;
import com.utn.vinoteca.features.cart.entity.CartEntity;
import com.utn.vinoteca.features.cart.repository.CartRepository;
import com.utn.vinoteca.features.cart_item.entity.CartItemEntity;
import com.utn.vinoteca.features.category.entity.CategoryEntity;
import com.utn.vinoteca.features.category.repository.CategoryRepository;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.product.repository.ProductRepository;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.productVariant.repository.ProductVariantRepository;
import com.utn.vinoteca.features.stockMovement.entity.StockMovementEntity;
import com.utn.vinoteca.features.stockMovement.repository.StockMovementRepository;
import com.utn.vinoteca.features.supplier.entity.SupplierEntity;
import com.utn.vinoteca.features.supplier.repository.SupplierRepository;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import com.utn.vinoteca.testsupport.IntegrationTestDatabase;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Base de los tests de integracion que necesitan un MySQL real (locks de
 * InnoDB, aislamiento REPEATABLE READ).
 *
 * Usa una instancia MySQL 8.0 EXCLUSIVA para tests (127.0.0.1:3316, esquema
 * vinoteca_it_test, usuario vinoteca_it) y deja que Hibernate cree y borre el
 * esquema ahi. IntegrationTestDatabase se niega a conectarse al puerto 3306
 * (MySQL80), al 3307 (desarrollo) o a un esquema que no termine en _test, y
 * falla con un mensaje claro si la base no esta disponible: los tests nunca
 * se saltean en silencio. Ver docs/pruebas-integracion.md.
 */
@SpringBootTest(properties = {
        "spring.docker.compose.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "app.orders.expiration.enabled=false",
        "app.mercadopago.reconciliation.enabled=false",
        "app.inventory-snapshots.enabled=false",
        // Recuperacion de contrasena habilitada y sin tope por cuenta que moleste a otras suites; el tope
        // real (3 por hora) y el caso apagado se prueban en PasswordRecovery*IntegrationTest.
        "app.password-recovery.enabled=true",
        "app.password-recovery.max-requests-per-hour-per-account=100",
        // La limpieza de registros abandonados se prueba llamando al servicio, no esperando al reloj.
        "app.email-verification.abandoned-cleanup.enabled=false",
        // Las pruebas NUNCA envian correo real, aunque el .env local tenga Brevo configurado.
        "app.mail.enabled=false",
        // Las suites crean decenas de clientes desde la misma IP: el tope por IP del registro y
        // del reenvio se sube aqui; sus valores reales se prueban en RegistrationRateLimitIntegrationTest.
        "app.email-verification.max-registrations-per-ip-per-hour=100000",
        "app.email-verification.max-resends-per-ip-per-hour=100000",
        // Nunca Cloudinary real en las pruebas: credenciales ficticias (aunque el .env local tenga las reales) y, ademas,
        // FakeCloudinaryConfig reemplaza el almacenamiento.
        "app.cloudinary.cloud-name=pruebas-sin-red",
        "app.cloudinary.api-key=clave-ficticia",
        "app.cloudinary.api-secret=secreto-ficticio",
        // Nunca Geoapify real en las pruebas, aunque el .env local tenga la clave.
        "app.geocoding.api-key=",
        "app.geocoding.base-url=http://127.0.0.1:1",
        // El reintento de pendientes se prueba llamando al servicio, no esperando al reloj.
        "app.storage.pending-retry.enabled=false",
        "jwt.secret=integration-test-secret-key-only-for-tests-0123456789-abcdefghij",
        "jwt.expiration=3600000"
})
@Import(FakeCloudinaryConfig.class)
public abstract class AbstractMySqlIntegrationTest {

    // La base se valida una sola vez por corrida: el contexto de Spring se
    // cachea entre clases y debe seguir apuntando a la misma base.
    private static final IntegrationTestDatabase.Settings DATABASE = IntegrationTestDatabase.resolve();

    @DynamicPropertySource
    static void mysqlProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::url);
        registry.add("spring.datasource.username", DATABASE::user);
        registry.add("spring.datasource.password", DATABASE::password);
    }

    // Evita enviar mails reales durante los tests.
    @MockitoBean
    protected IEmailService emailService;

    @Autowired
    protected PlatformTransactionManager transactionManager;

    @Autowired
    protected SupplierRepository supplierRepository;

    @Autowired
    protected CategoryRepository categoryRepository;

    @Autowired
    protected BrandRepository brandRepository;

    @Autowired
    protected ProductRepository productRepository;

    @Autowired
    protected ProductVariantRepository productVariantRepository;

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected CartRepository cartRepository;

    @Autowired
    protected StockMovementRepository stockMovementRepository;

    @Autowired
    private IPaymentService paymentConfirmation;

    @Autowired
    private com.utn.vinoteca.features.payment.service.TransferSettingsService transferAccount;

    /** Cuenta ficticia: sin datos de cobro la transferencia esta deshabilitada. */
    @org.junit.jupiter.api.BeforeEach
    void loadTransferAccount() {
        transferAccount.update(new com.utn.vinoteca.features.payment.dto.TransferSettingsRequestDTO(
                "Titular de Prueba", "Banco de Prueba", "0000000000000000000000", "prueba.alias", "2235580912"), "nadie");
    }

    /** Hace de la confirmacion valida (manual o del proveedor), que todavia no tiene endpoint. */
    protected void confirmPayment(String orderId) {
        assertThat(paymentConfirmation.approve(java.util.UUID.fromString(orderId))).isEqualTo(PaymentResolution.APPLIED);
    }

    protected TransactionTemplate transaction() {
        return new TransactionTemplate(transactionManager);
    }

    /** Crea un producto activo con una unica variante activa y el stock indicado. */
    protected ProductVariantEntity createVariant(int stock) {
        return transaction().execute(status -> {
            String suffix = UUID.randomUUID().toString();

            SupplierEntity supplier = supplierRepository.save(SupplierEntity.builder()
                    .name("Proveedor " + suffix)
                    .contact("contacto")
                    .active(true)
                    .build());

            CategoryEntity category = categoryRepository.save(CategoryEntity.builder()
                    .name("Categoria " + suffix)
                    .active(true)
                    .build());

            BrandEntity brand = brandRepository.save(BrandEntity.builder()
                    .name("Marca " + suffix)
                    .active(true)
                    .build());

            ProductEntity product = productRepository.save(ProductEntity.builder()
                    .name("Producto " + suffix)
                    .active(true)
                    .supplier(supplier)
                    .category(category)
                    .brand(brand)
                    .build());

            return productVariantRepository.save(ProductVariantEntity.builder()
                    .attribute("750 ml")
                    .price(new BigDecimal("100.00"))
                    .stock(stock)
                    .active(true)
                    .product(product)
                    .build());
        });
    }

    /** Agrega otra variante al producto de una variante existente. */
    protected ProductVariantEntity addVariant(ProductVariantEntity sibling, String attribute,
                                              String price, int stock, boolean active) {
        return transaction().execute(status -> {
            ProductEntity product = productVariantRepository.findById(sibling.getId()).orElseThrow().getProduct();

            return productVariantRepository.save(ProductVariantEntity.builder()
                    .attribute(attribute)
                    .price(new BigDecimal(price))
                    .stock(stock)
                    .active(active)
                    .product(product)
                    .build());
        });
    }

    /** Producto de la variante, con categoria, marca y proveedor ya cargados. */
    protected ProductEntity productOf(ProductVariantEntity variant) {
        return transaction().execute(status -> {
            ProductEntity product = productVariantRepository.findById(variant.getId()).orElseThrow().getProduct();
            product.getName();
            product.getCategory().getName();
            product.getBrand().getName();
            product.getSupplier().getName();
            return product;
        });
    }

    protected ProductVariantEntity reload(ProductVariantEntity variant) {
        return transaction().execute(status ->
                productVariantRepository.findById(variant.getId()).orElseThrow());
    }

    /** Crea un cliente activo con un carrito que contiene la variante indicada. */
    protected UserEntity createBuyerWithCart(ProductVariantEntity variant, int quantity) {
        return transaction().execute(status -> {
            UserEntity user = userRepository.save(UserEntity.builder()
                    .email("buyer-" + UUID.randomUUID() + "@test.com")
                    .name("Comprador")
                    .lastName("Test")
                    .password("no-se-usa")
                    .birthDate(java.time.LocalDate.of(1990, 5, 20))
                    .active(true)
                    .createdAt(LocalDateTime.now())
                    .build());

            CartEntity cart = CartEntity.builder()
                    .user(user)
                    .cartItems(new ArrayList<>())
                    .build();

            cart.addCartItem(CartItemEntity.builder()
                    .productVariant(productVariantRepository.getReferenceById(variant.getId()))
                    .quantity(quantity)
                    .build());

            cartRepository.save(cart);
            return user;
        });
    }

    /** Stock confirmado en la base, leido en una transaccion nueva. */
    protected int currentStock(ProductVariantEntity variant) {
        return transaction().execute(status ->
                productVariantRepository.findById(variant.getId()).orElseThrow().getStock());
    }

    protected List<StockMovementEntity> movementsOf(ProductVariantEntity variant) {
        return transaction().execute(status ->
                List.copyOf(stockMovementRepository.findByVariantExternalId(variant.getExternalId())));
    }
}
