package com.utn.corralon.features.cart.service;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.CheckoutPriceChangedException;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.exception.StockInsufficientException;
import com.utn.corralon.features.cart.dto.CartRequestDTO;
import com.utn.corralon.features.cart.dto.CartResponseDTO;
import com.utn.corralon.features.cart.dto.CheckoutResultDTO;
import com.utn.corralon.features.cart.entity.CartEntity;
import com.utn.corralon.features.cart.repository.CartRepository;
import com.utn.corralon.features.cart_item.dto.CartItemAvailability;
import com.utn.corralon.features.cart_item.dto.CartItemQuantityUpdateDTO;
import com.utn.corralon.features.cart_item.dto.CartItemRequestDTO;
import com.utn.corralon.features.cart_item.dto.CartItemResponseDTO;
import com.utn.corralon.features.cart_item.entity.CartItemEntity;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.enums.DeliveryType;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.mapper.OrderMapper;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.order.service.OrderService;
import com.utn.corralon.features.order.util.CheckoutCanonicalPayload;
import com.utn.corralon.features.pricing.engine.PriceQuote;
import com.utn.corralon.features.pricing.engine.PriceSource;
import com.utn.corralon.features.pricing.service.PricingService;
import com.utn.corralon.features.product.entity.ProductEntity;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.productVariant.repository.ProductVariantRepository;
import com.utn.corralon.features.stockMovement.service.IStockService;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CartServiceImplTest {

    private static final String USER_EMAIL = "user@test.com";

    @Mock
    private CartRepository cartRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ProductVariantRepository productVariantRepository;

    @Mock
    private ModelMapper modelMapper;

    @Mock
    private OrderService orderService;

    @Mock
    private PricingService pricingService;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderMapper orderMapper;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private IStockService stockService;

    @InjectMocks
    private CartServiceImpl cartService;

    private UserEntity user;

    // Precio unitario que el motor de precios (simulado) devuelve para una variante y cantidad; si no se indica, el minorista.
    private final Map<String, BigDecimal> unitPrices = new HashMap<>();

    private void unitPrice(ProductVariantEntity variant, int quantity, String price) {
        unitPrices.put(variant.getExternalId() + ":" + quantity, new BigDecimal(price));
    }

    private PriceQuote quoteFor(PricingService.QuoteRequest request) {
        ProductVariantEntity variant = request.variant();
        int quantity = request.quantity();
        BigDecimal retail = variant.getPrice().setScale(2);
        BigDecimal unit = unitPrices.getOrDefault(variant.getExternalId() + ":" + quantity, retail);
        BigDecimal original = retail.multiply(BigDecimal.valueOf(quantity)).setScale(2);
        BigDecimal finalTotal = unit.multiply(BigDecimal.valueOf(quantity)).setScale(2);

        return new PriceQuote(quantity, retail, original, finalTotal, original.subtract(finalTotal).max(BigDecimal.ZERO),
                finalTotal.compareTo(original) == 0 ? PriceSource.RETAIL : PriceSource.WHOLESALE, null);
    }

    @BeforeEach
    void setUp() {
        user = UserEntity.builder()
                .id(1L)
                .externalId(UUID.randomUUID())
                .email(USER_EMAIL)
                .name("Usuario")
                .lastName("Prueba")
                .password("secret")
                .active(true)
                .build();

        TransactionTemplate synchronousTemplate = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(null);
            }
        };
        cartService.setTransactionTemplate(synchronousTemplate);

        // El motor de precios se simula con una cotizacion por linea (el carrito cotiza todo en un solo lote).
        lenient().when(pricingService.quoteAll(any())).thenAnswer(invocation ->
                invocation.<List<PricingService.QuoteRequest>>getArgument(0).stream().map(this::quoteFor).toList());
    }

    @Test
    void createOrUpdateCart_shouldCreateCartAndExposeUserAndCartIdentifiers() {
        UUID variantId = UUID.randomUUID();
        ProductVariantEntity variant = variant(variantId, "750ml", "100.00", 10, true);

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.empty());
        when(productVariantRepository.findByExternalId(variantId)).thenReturn(Optional.of(variant));
        when(cartRepository.save(any(CartEntity.class))).thenAnswer(invocation -> {
            CartEntity savedCart = invocation.getArgument(0, CartEntity.class);
            if (savedCart.getExternalId() == null) {
                savedCart.setExternalId(UUID.randomUUID());
            }
            if (savedCart.getLastUpdated() == null) {
                savedCart.setLastUpdated(LocalDateTime.now());
            }
            return savedCart;
        });
        stubModelMapper();
        unitPrice(variant, 2, "100.00");

        CartRequestDTO request = CartRequestDTO.builder()
                .items(List.of(itemRequest(variantId, 2)))
                .build();

        CartResponseDTO response = cartService.createOrUpdateCart(USER_EMAIL, request);

        assertThat(response.getExternalId()).isNotNull();
        assertThat(response.getUserExternalId()).isEqualTo(user.getExternalId());
        assertThat(response.getLastUpdated()).isNotNull();
        assertThat(response.getCartItems()).hasSize(1);

        CartItemResponseDTO responseItem = response.getCartItems().get(0);
        assertThat(responseItem.getCartExternalId()).isEqualTo(response.getExternalId());
        assertThat(responseItem.getProductVariantExternalId()).isEqualTo(variantId);
        assertThat(responseItem.getQuantity()).isEqualTo(2);
        assertThat(responseItem.getUnitPrice()).isEqualByComparingTo("100.00");
        assertThat(response.getTotalAmount()).isEqualByComparingTo("200.00");

        verify(cartRepository).save(any(CartEntity.class));
    }

    @Test
    void createOrUpdateCart_shouldRejectDuplicatedVariantsWithBadRequest() {
        UUID variantId = UUID.randomUUID();

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));

        CartRequestDTO request = CartRequestDTO.builder()
                .items(List.of(
                        itemRequest(variantId, 1),
                        itemRequest(variantId, 2)
                ))
                .build();

        assertThatThrownBy(() -> cartService.createOrUpdateCart(USER_EMAIL, request))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Duplicate product variant ID");

        verifyNoInteractions(cartRepository, productVariantRepository, pricingService);
    }

    @Test
    void updateCartItemQuantity_shouldUpdateOnlyRequestedItem() {
        ProductVariantEntity variantA = variant(UUID.randomUUID(), "A", "100.00", 10, true);
        ProductVariantEntity variantB = variant(UUID.randomUUID(), "B", "50.00", 10, true);
        CartEntity cart = cart(List.of(
                cartItem(variantA, 1),
                cartItem(variantB, 2)
        ));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));
        when(cartRepository.save(cart)).thenReturn(cart);
        stubModelMapper();
        unitPrice(variantA, 3, "90.00");
        unitPrice(variantB, 2, "50.00");

        CartResponseDTO response = cartService.updateCartItemQuantity(
                USER_EMAIL,
                variantA.getExternalId(),
                new CartItemQuantityUpdateDTO(3));

        assertThat(response.getCartItems()).hasSize(2);
        assertThat(quantityOf(cart, variantA)).isEqualTo(3);
        assertThat(quantityOf(cart, variantB)).isEqualTo(2);
        assertThat(response.getTotalAmount()).isEqualByComparingTo("370.00");

        verify(cartRepository).save(cart);
    }

    @Test
    void removeCartItem_shouldRemoveOnlyRequestedVariantAndKeepOtherItems() {
        ProductVariantEntity removedVariant = variant(UUID.randomUUID(), "A", "100.00", 10, true);
        ProductVariantEntity keptVariant = variant(UUID.randomUUID(), "B", "50.00", 10, true);
        CartItemEntity removedItem = cartItem(removedVariant, 1);
        CartEntity cart = cart(List.of(
                removedItem,
                cartItem(keptVariant, 2)
        ));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));
        when(cartRepository.save(cart)).thenReturn(cart);
        stubModelMapper();
        unitPrice(keptVariant, 2, "50.00");

        CartResponseDTO response = cartService.removeCartItem(
                USER_EMAIL,
                removedVariant.getExternalId());

        assertThat(cart.getCartItems()).hasSize(1);
        assertThat(cart.getCartItems().get(0).getProductVariant().getExternalId())
                .isEqualTo(keptVariant.getExternalId());
        assertThat(removedItem.getCart()).isNull();

        assertThat(response.getCartItems()).hasSize(1);
        CartItemResponseDTO responseItem = response.getCartItems().get(0);
        assertThat(responseItem.getProductVariantExternalId())
                .isEqualTo(keptVariant.getExternalId());
        assertThat(responseItem.getCartExternalId()).isEqualTo(cart.getExternalId());
        assertThat(response.getTotalAmount()).isEqualByComparingTo("100.00");

        verify(cartRepository).save(cart);
    }

    @Test
    void removeCartItem_shouldNotRemoveItemBelongingToAnotherUserCart() {
        ProductVariantEntity currentUserVariant = variant(UUID.randomUUID(), "A", "100.00", 10, true);
        ProductVariantEntity otherUserVariant = variant(UUID.randomUUID(), "B", "50.00", 10, true);
        CartEntity currentUserCart = cart(List.of(cartItem(currentUserVariant, 1)));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(currentUserCart));

        assertThatThrownBy(() -> cartService.removeCartItem(
                USER_EMAIL,
                otherUserVariant.getExternalId()))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining(otherUserVariant.getExternalId().toString());

        assertThat(currentUserCart.getCartItems()).hasSize(1);
        assertThat(currentUserCart.getCartItems().get(0).getProductVariant().getExternalId())
                .isEqualTo(currentUserVariant.getExternalId());

        verify(cartRepository, never()).save(any(CartEntity.class));
    }

    @Test
    void removeCartItem_shouldThrowNotFoundWhenVariantIsNotInCart() {
        ProductVariantEntity variant = variant(UUID.randomUUID(), "A", "100.00", 10, true);
        CartEntity cart = cart(List.of(cartItem(variant, 1)));
        UUID missingVariantId = UUID.randomUUID();

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));

        assertThatThrownBy(() -> cartService.removeCartItem(USER_EMAIL, missingVariantId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining(missingVariantId.toString());

        assertThat(cart.getCartItems()).hasSize(1);

        verify(cartRepository, never()).save(any(CartEntity.class));
    }

    private CartItemRequestDTO itemRequest(UUID productVariantId, int quantity) {
        return CartItemRequestDTO.builder()
                .productVariantId(productVariantId)
                .quantity(quantity)
                .build();
    }

    private ProductVariantEntity variant(
            UUID externalId,
            String attribute,
            String price,
            int stock,
            boolean active) {

        ProductEntity product = ProductEntity.builder()
                .externalId(UUID.randomUUID())
                .name("Producto " + attribute)
                .active(true)
                .build();

        return ProductVariantEntity.builder()
                .externalId(externalId)
                .attribute(attribute)
                .price(new BigDecimal(price))
                .stock(stock)
                .active(active)
                .product(product)
                .build();
    }

    // ---------------------------------------------------------------------
    // CAR-01 / CAR-02 / CAR-03 y cantidades
    // ---------------------------------------------------------------------

    @Test
    void addCartItem_shouldAddTheVariantEvenIfAnotherItemIsNoLongerAvailable() {
        ProductVariantEntity disabled = variant(UUID.randomUUID(), "A", "100.00", 10, false);
        ProductVariantEntity added = variant(UUID.randomUUID(), "B", "50.00", 10, true);
        CartEntity cart = cart(List.of(cartItem(disabled, 1)));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));
        when(productVariantRepository.findByExternalId(added.getExternalId())).thenReturn(Optional.of(added));
        when(cartRepository.save(cart)).thenReturn(cart);
        stubModelMapper();
        unitPrice(disabled, 1, "100.00");
        unitPrice(added, 2, "50.00");

        CartResponseDTO response = cartService.addCartItem(
                USER_EMAIL, itemRequest(added.getExternalId(), 2));

        assertThat(quantityOf(cart, added)).isEqualTo(2);
        assertThat(quantityOf(cart, disabled)).isEqualTo(1);

        CartItemResponseDTO disabledItem = itemOf(response, disabled);
        assertThat(disabledItem.getAvailable()).isFalse();
        assertThat(disabledItem.getAvailability()).isEqualTo(CartItemAvailability.VARIANT_INACTIVE);
        assertThat(disabledItem.getAvailableStock()).isZero();

        CartItemResponseDTO addedItem = itemOf(response, added);
        assertThat(addedItem.getAvailable()).isTrue();
        assertThat(addedItem.getAvailability()).isEqualTo(CartItemAvailability.AVAILABLE);
        assertThat(addedItem.getAvailableStock()).isEqualTo(10);

        // El total solo cuenta el item disponible y el carrito no es comprable
        // hasta quitar el que no lo esta.
        assertThat(response.getTotalAmount()).isEqualByComparingTo("100.00");
        assertThat(response.getPurchasable()).isFalse();
    }

    @Test
    void addCartItem_shouldSumUnitsWhenTheVariantIsAlreadyInTheCart() {
        ProductVariantEntity variant = variant(UUID.randomUUID(), "A", "100.00", 10, true);
        CartEntity cart = cart(List.of(cartItem(variant, 3)));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));
        when(productVariantRepository.findByExternalId(variant.getExternalId())).thenReturn(Optional.of(variant));
        when(cartRepository.save(cart)).thenReturn(cart);
        stubModelMapper();
        unitPrice(variant, 5, "100.00");

        CartResponseDTO response = cartService.addCartItem(
                USER_EMAIL, itemRequest(variant.getExternalId(), 2));

        assertThat(cart.getCartItems()).hasSize(1);
        assertThat(quantityOf(cart, variant)).isEqualTo(5);
        assertThat(response.getPurchasable()).isTrue();
        assertThat(response.getTotalAmount()).isEqualByComparingTo("500.00");
    }

    @Test
    void addCartItem_shouldRejectAnInactiveVariantNamingIt() {
        ProductVariantEntity disabled = variant(UUID.randomUUID(), "750ml", "100.00", 10, false);

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.empty());
        when(productVariantRepository.findByExternalId(disabled.getExternalId())).thenReturn(Optional.of(disabled));

        assertThatThrownBy(() -> cartService.addCartItem(
                USER_EMAIL, itemRequest(disabled.getExternalId(), 1)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("\"Producto 750ml - 750ml\" ya no está disponible para la venta.");

        verify(cartRepository, never()).save(any(CartEntity.class));
    }

    @Test
    void addCartItem_shouldRejectMoreUnitsThanStockCountingWhatIsAlreadyInTheCart() {
        ProductVariantEntity variant = variant(UUID.randomUUID(), "750ml", "100.00", 4, true);
        CartEntity cart = cart(List.of(cartItem(variant, 3)));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));
        when(productVariantRepository.findByExternalId(variant.getExternalId())).thenReturn(Optional.of(variant));

        assertThatThrownBy(() -> cartService.addCartItem(
                USER_EMAIL, itemRequest(variant.getExternalId(), 2)))
                .isInstanceOf(StockInsufficientException.class)
                .hasMessage("No hay stock suficiente de \"Producto 750ml - 750ml\": "
                        + "la cantidad solicitada es 5 y quedan 4.");

        assertThat(quantityOf(cart, variant)).isEqualTo(3);
        verify(cartRepository, never()).save(any(CartEntity.class));
    }

    @Test
    void addCartItem_shouldRejectAVariantWithoutStock() {
        ProductVariantEntity variant = variant(UUID.randomUUID(), "750ml", "100.00", 0, true);

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.empty());
        when(productVariantRepository.findByExternalId(variant.getExternalId())).thenReturn(Optional.of(variant));

        assertThatThrownBy(() -> cartService.addCartItem(
                USER_EMAIL, itemRequest(variant.getExternalId(), 1)))
                .isInstanceOf(StockInsufficientException.class)
                .hasMessage("\"Producto 750ml - 750ml\" no tiene stock disponible.");
    }

    @Test
    void addCartItem_shouldRejectQuantitiesBelowOneWithoutChangingThem() {
        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.empty());

        for (Integer invalid : new Integer[]{-3, 0, null}) {
            CartItemRequestDTO request = CartItemRequestDTO.builder()
                    .productVariantId(UUID.randomUUID())
                    .quantity(invalid)
                    .build();

            assertThatThrownBy(() -> cartService.addCartItem(USER_EMAIL, request))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessage("La cantidad mínima es 1.");
        }

        verify(cartRepository, never()).save(any(CartEntity.class));
        verifyNoInteractions(productVariantRepository);
    }

    @Test
    void updateCartItemQuantity_shouldRejectQuantitiesBelowOneAndKeepTheItem() {
        ProductVariantEntity variant = variant(UUID.randomUUID(), "A", "100.00", 10, true);
        CartEntity cart = cart(List.of(cartItem(variant, 2)));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));

        for (Integer invalid : new Integer[]{-3, 0, null}) {
            assertThatThrownBy(() -> cartService.updateCartItemQuantity(
                    USER_EMAIL, variant.getExternalId(), new CartItemQuantityUpdateDTO(invalid)))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessage("La cantidad mínima es 1.");
        }

        // Ni se transforma en otra cantidad ni se elimina el item.
        assertThat(quantityOf(cart, variant)).isEqualTo(2);
        verify(cartRepository, never()).save(any(CartEntity.class));
    }

    @Test
    void updateCartItemQuantity_shouldAllowLoweringTheQuantityToWhatIsLeftInStock() {
        ProductVariantEntity variant = variant(UUID.randomUUID(), "A", "100.00", 2, true);
        CartEntity cart = cart(List.of(cartItem(variant, 5)));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));
        when(cartRepository.save(cart)).thenReturn(cart);
        stubModelMapper();
        unitPrice(variant, 2, "100.00");

        CartResponseDTO response = cartService.updateCartItemQuantity(
                USER_EMAIL, variant.getExternalId(), new CartItemQuantityUpdateDTO(2));

        assertThat(quantityOf(cart, variant)).isEqualTo(2);
        assertThat(response.getPurchasable()).isTrue();
    }

    @Test
    void updateCartItemQuantity_shouldRejectChangingAnItemThatIsNoLongerAvailable() {
        ProductVariantEntity disabled = variant(UUID.randomUUID(), "750ml", "100.00", 10, false);
        CartEntity cart = cart(List.of(cartItem(disabled, 2)));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));

        assertThatThrownBy(() -> cartService.updateCartItemQuantity(
                USER_EMAIL, disabled.getExternalId(), new CartItemQuantityUpdateDTO(1)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("ya no está disponible para la venta");

        assertThat(quantityOf(cart, disabled)).isEqualTo(2);
    }

    @Test
    void createOrUpdateCart_shouldKeepAnUnavailableItemWhenItsQuantityDoesNotGrow() {
        ProductVariantEntity disabled = variant(UUID.randomUUID(), "A", "100.00", 10, false);
        ProductVariantEntity added = variant(UUID.randomUUID(), "B", "50.00", 10, true);
        CartEntity cart = cart(List.of(cartItem(disabled, 2)));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));
        when(productVariantRepository.findByExternalId(added.getExternalId())).thenReturn(Optional.of(added));
        when(cartRepository.save(cart)).thenReturn(cart);
        stubModelMapper();
        unitPrice(disabled, 2, "100.00");
        unitPrice(added, 1, "50.00");

        CartRequestDTO request = CartRequestDTO.builder()
                .items(List.of(
                        itemRequest(disabled.getExternalId(), 2),
                        itemRequest(added.getExternalId(), 1)))
                .build();

        CartResponseDTO response = cartService.createOrUpdateCart(USER_EMAIL, request);

        assertThat(cart.getCartItems()).hasSize(2);
        assertThat(response.getPurchasable()).isFalse();
        assertThat(response.getTotalAmount()).isEqualByComparingTo("50.00");
    }

    @Test
    void createOrUpdateCart_shouldStillRejectAskingForMoreUnitsOfAnUnavailableItem() {
        ProductVariantEntity disabled = variant(UUID.randomUUID(), "A", "100.00", 10, false);
        CartEntity cart = cart(List.of(cartItem(disabled, 2)));

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUser(user)).thenReturn(Optional.of(cart));

        CartRequestDTO request = CartRequestDTO.builder()
                .items(List.of(itemRequest(disabled.getExternalId(), 3)))
                .build();

        assertThatThrownBy(() -> cartService.createOrUpdateCart(USER_EMAIL, request))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("ya no está disponible para la venta");

        assertThat(quantityOf(cart, disabled)).isEqualTo(2);
    }

    @Test
    void checkout_whenAnItemIsNoLongerAvailable_shouldRejectNamingItWithoutCreatingTheOrder() {
        ProductVariantEntity disabled = variant(UUID.randomUUID(), "750ml", "100.00", 10, false);
        ProductVariantEntity available = variant(UUID.randomUUID(), "1500ml", "200.00", 10, true);
        CartEntity cart = cart(List.of(cartItem(disabled, 1), cartItem(available, 1)));
        String idempotencyKey = "key-unavailable-item";

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey)).thenReturn(Optional.empty());
        when(cartRepository.findByUserForUpdate(user)).thenReturn(Optional.of(cart));

        assertThatThrownBy(() -> cartService.checkout(USER_EMAIL, null, DeliveryType.PICKUP, idempotencyKey))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("No se puede finalizar la compra")
                .hasMessageContaining("\"Producto 750ml - 750ml\" ya no está disponible para la venta")
                .hasMessageNotContaining("1500ml");

        // El lock se toma antes de validar, para decidir con datos confirmados.
        verify(stockService).lockVariantsForUpdate(any());
        verify(orderService, never()).createFromCart(any(), any(), any(), any(), any(), any());
        assertThat(cart.getCartItems()).hasSize(2);
    }

    private CartItemResponseDTO itemOf(CartResponseDTO response, ProductVariantEntity variant) {
        return response.getCartItems().stream()
                .filter(item -> variant.getExternalId().equals(item.getProductVariantExternalId()))
                .findFirst()
                .orElseThrow();
    }

    private CartItemEntity cartItem(ProductVariantEntity variant, int quantity) {
        return CartItemEntity.builder()
                .externalId(UUID.randomUUID())
                .productVariant(variant)
                .quantity(quantity)
                .createdAt(LocalDateTime.now())
                .build();
    }

    private CartEntity cart(List<CartItemEntity> items) {
        CartEntity cart = CartEntity.builder()
                .externalId(UUID.randomUUID())
                .user(user)
                .lastUpdated(LocalDateTime.now())
                .cartItems(new ArrayList<>(items))
                .build();

        items.forEach(item -> item.setCart(cart));

        return cart;
    }

    private Integer quantityOf(CartEntity cart, ProductVariantEntity variant) {
        return cart.getCartItems().stream()
                .filter(item -> item.getProductVariant().getExternalId()
                        .equals(variant.getExternalId()))
                .findFirst()
                .map(CartItemEntity::getQuantity)
                .orElse(null);
    }

    private void stubModelMapper() {
        when(modelMapper.map(any(CartEntity.class), eq(CartResponseDTO.class)))
                .thenAnswer(invocation -> new CartResponseDTO());

        when(modelMapper.map(any(CartItemEntity.class), eq(CartItemResponseDTO.class)))
                .thenAnswer(invocation -> {
                    CartItemEntity item = invocation.getArgument(0, CartItemEntity.class);
                    CartItemResponseDTO response = new CartItemResponseDTO();
                    response.setExternalId(item.getExternalId());
                    response.setQuantity(item.getQuantity());
                    response.setCreatedAt(item.getCreatedAt());
                    return response;
                });
    }

    @Test
    void checkout_whenValidNewOrder_shouldCreateOrderEmptyCartAndReturnCreated() {
        UUID addressId = UUID.randomUUID();
        String idempotencyKey = "key-checkout-001";
        String expectedHash = CheckoutCanonicalPayload.computeHash(DeliveryType.DELIVERY, addressId);

        UUID var1Id = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID var2Id = UUID.fromString("00000000-0000-0000-0000-000000000001");

        ProductVariantEntity var1 = variant(var1Id, "750ml", "100.00", 10, true);
        ProductVariantEntity var2 = variant(var2Id, "1500ml", "200.00", 5, true);

        CartEntity cart = CartEntity.builder()
                .id(10L)
                .externalId(UUID.randomUUID())
                .user(user)
                .cartItems(new ArrayList<>(List.of(
                        CartItemEntity.builder().id(101L).productVariant(var1).quantity(2).build(),
                        CartItemEntity.builder().id(102L).productVariant(var2).quantity(1).build()
                )))
                .build();

        OrderResponseDTO createdOrderDTO = new OrderResponseDTO();
        createdOrderDTO.setExternalId(UUID.randomUUID());

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey)).thenReturn(Optional.empty());
        when(cartRepository.findByUserForUpdate(user)).thenReturn(Optional.of(cart));
        when(orderService.createFromCart(eq(cart), eq(addressId), eq(DeliveryType.DELIVERY), eq(idempotencyKey), eq(expectedHash), any()))
                .thenReturn(createdOrderDTO);

        CheckoutResultDTO result = cartService.checkout(USER_EMAIL, addressId, DeliveryType.DELIVERY, idempotencyKey);

        assertThat(result).isNotNull();
        assertThat(result.isReplay()).isFalse();
        assertThat(result.getOrder()).isEqualTo(createdOrderDTO);
        assertThat(cart.getCartItems()).isEmpty();
        verify(cartRepository).save(cart);

        // El bloqueo de variantes se delega en StockService (que ordena los IDs
        // y relee cada variante bajo lock) y ocurre antes de crear el pedido.
        InOrder inOrder = Mockito.inOrder(stockService, orderService);
        inOrder.verify(stockService).lockVariantsForUpdate(List.of(var1Id, var2Id));
        inOrder.verify(orderService).createFromCart(eq(cart), eq(addressId), eq(DeliveryType.DELIVERY), eq(idempotencyKey), eq(expectedHash), any());
    }

    // ------------------------------------------------------------------ expectedTotal

    /** Carrito de 2 x 100,00 + 1 x 200,00 = 400,00. */
    private CartEntity cartOf400() {
        ProductVariantEntity var1 = variant(UUID.randomUUID(), "750ml", "100.00", 10, true);
        ProductVariantEntity var2 = variant(UUID.randomUUID(), "1500ml", "200.00", 5, true);

        return CartEntity.builder()
                .id(10L)
                .externalId(UUID.randomUUID())
                .user(user)
                .cartItems(new ArrayList<>(List.of(
                        CartItemEntity.builder().id(101L).productVariant(var1).quantity(2).build(),
                        CartItemEntity.builder().id(102L).productVariant(var2).quantity(1).build())))
                .build();
    }

    private void stubCheckoutOf(CartEntity cart, String key) {
        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(orderRepository.findByUserAndIdempotencyKey(user, key)).thenReturn(Optional.empty());
        when(cartRepository.findByUserForUpdate(user)).thenReturn(Optional.of(cart));
    }

    @Test
    void checkout_withExpectedTotalThatMatches_savesTheSameQuotesThatWereCompared() {
        CartEntity cart = cartOf400();
        stubCheckoutOf(cart, "key-expected-ok");
        OrderResponseDTO created = new OrderResponseDTO();
        when(orderService.createFromCart(any(), any(), any(), any(), any(), any())).thenReturn(created);

        // 400 sin decimales equivale a 400,00.
        CheckoutResultDTO result = cartService.checkout(
                USER_EMAIL, null, DeliveryType.PICKUP, "key-expected-ok", new BigDecimal("400"));

        assertThat(result.getOrder()).isSameAs(created);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<PriceQuote>> quotes = ArgumentCaptor.forClass(List.class);
        verify(orderService).createFromCart(eq(cart), any(), eq(DeliveryType.PICKUP), eq("key-expected-ok"), any(), quotes.capture());
        assertThat(quotes.getValue()).hasSize(2);
        assertThat(CartPricing.finalTotal(quotes.getValue())).isEqualByComparingTo("400.00");
    }

    @Test
    void checkout_withExpectedTotalThatDiffers_createsNothingAndLeavesTheCartAndStockAsTheyWere() {
        CartEntity cart = cartOf400();
        stubCheckoutOf(cart, "key-expected-bad");

        assertThatThrownBy(() -> cartService.checkout(
                USER_EMAIL, null, DeliveryType.PICKUP, "key-expected-bad", new BigDecimal("399.99")))
                .isInstanceOfSatisfying(CheckoutPriceChangedException.class, ex -> {
                    assertThat(ex.getExpectedTotal()).isEqualByComparingTo("399.99");
                    assertThat(ex.getCurrentTotal()).isEqualByComparingTo("400.00");
                });

        verify(orderService, never()).createFromCart(any(), any(), any(), any(), any(), any());
        verify(cartRepository, never()).save(any());
        assertThat(cart.getCartItems()).hasSize(2);
    }

    @Test
    void checkout_withoutExpectedTotal_doesNotCompareAnything() {
        CartEntity cart = cartOf400();
        stubCheckoutOf(cart, "key-no-expected");
        when(orderService.createFromCart(any(), any(), any(), any(), any(), any())).thenReturn(new OrderResponseDTO());

        CheckoutResultDTO result = cartService.checkout(USER_EMAIL, null, DeliveryType.PICKUP, "key-no-expected", null);

        assertThat(result.isReplay()).isFalse();
        verify(orderService).createFromCart(any(), any(), any(), any(), any(), any());
    }

    @Test
    void checkout_withAnInvalidExpectedTotal_isRejectedBeforeTouchingAnything() {
        assertThatThrownBy(() -> cartService.checkout(
                USER_EMAIL, null, DeliveryType.PICKUP, "key-x", new BigDecimal("-1.00")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("negativo");
        assertThatThrownBy(() -> cartService.checkout(
                USER_EMAIL, null, DeliveryType.PICKUP, "key-x", new BigDecimal("10.001")))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("2 decimales");

        verifyNoInteractions(userRepository, cartRepository, orderRepository, orderService);
    }

    @Test
    void checkout_replayOfAnExistingOrder_ignoresAStaleExpectedTotal() {
        String key = "key-replay-stale";
        String hash = CheckoutCanonicalPayload.computeHash(DeliveryType.PICKUP, null);
        OrderEntity existing = OrderEntity.builder().id(55L).externalId(UUID.randomUUID()).user(user)
                .idempotencyKey(key).checkoutRequestHash(hash).status(OrderStatus.PENDING_PAYMENT).build();
        OrderResponseDTO dto = new OrderResponseDTO();

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(orderRepository.findByUserAndIdempotencyKey(user, key)).thenReturn(Optional.of(existing));
        when(orderMapper.toResponseDTO(existing)).thenReturn(dto);

        // El precio vigente ya no es 1,00, pero el pedido ya existe: se devuelve ese pedido, sin comparar ni crear otro.
        CheckoutResultDTO result = cartService.checkout(USER_EMAIL, null, DeliveryType.PICKUP, key, new BigDecimal("1.00"));

        assertThat(result.isReplay()).isTrue();
        assertThat(result.getOrder()).isSameAs(dto);
        verify(orderService, never()).createFromCart(any(), any(), any(), any(), any(), any());
    }

    @Test
    void checkout_whenReplayWithSameKeyAndSameParams_shouldReturnOriginalOrderWithoutDeductingStockOrTouchingCart() {
        UUID addressId = UUID.randomUUID();
        String idempotencyKey = "key-replay-001";
        String requestHash = CheckoutCanonicalPayload.computeHash(DeliveryType.DELIVERY, addressId);

        OrderEntity existingOrder = OrderEntity.builder()
                .id(55L)
                .externalId(UUID.randomUUID())
                .user(user)
                .idempotencyKey(idempotencyKey)
                .checkoutRequestHash(requestHash)
                .status(OrderStatus.PENDING_PAYMENT)
                .build();

        OrderResponseDTO existingDTO = new OrderResponseDTO();
        existingDTO.setExternalId(existingOrder.getExternalId());

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey)).thenReturn(Optional.of(existingOrder));
        when(orderMapper.toResponseDTO(existingOrder)).thenReturn(existingDTO);

        CheckoutResultDTO result = cartService.checkout(USER_EMAIL, addressId, DeliveryType.DELIVERY, idempotencyKey);

        assertThat(result).isNotNull();
        assertThat(result.isReplay()).isTrue();
        assertThat(result.getOrder()).isEqualTo(existingDTO);

        verify(cartRepository, never()).findByUserForUpdate(any());
        verify(stockService, never()).lockVariantsForUpdate(any());
        verify(orderService, never()).createFromCart(any(), any(), any(), any(), any(), any());
    }

    @Test
    void checkout_whenSameKeyWithDifferentParameters_shouldThrowConflict409() {
        UUID originalAddressId = UUID.randomUUID();
        String idempotencyKey = "key-conflict-001";
        String originalHash = CheckoutCanonicalPayload.computeHash(DeliveryType.DELIVERY, originalAddressId);

        OrderEntity existingOrder = OrderEntity.builder()
                .id(55L)
                .externalId(UUID.randomUUID())
                .user(user)
                .idempotencyKey(idempotencyKey)
                .checkoutRequestHash(originalHash)
                .build();

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey)).thenReturn(Optional.of(existingOrder));

        // Intento con diferente tipo de entrega (PICKUP sin direccion)
        assertThatThrownBy(() -> cartService.checkout(USER_EMAIL, null, DeliveryType.PICKUP, idempotencyKey))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Idempotency-Key already used with different");

        verify(orderService, never()).createFromCart(any(), any(), any(), any(), any(), any());
    }

    @Test
    void checkout_whenReplayAndCartAlreadyEmpty_shouldReturnOriginalOrder() {
        String idempotencyKey = "key-empty-cart-replay";
        String requestHash = CheckoutCanonicalPayload.computeHash(DeliveryType.PICKUP, null);

        OrderEntity existingOrder = OrderEntity.builder()
                .id(88L)
                .externalId(UUID.randomUUID())
                .user(user)
                .idempotencyKey(idempotencyKey)
                .checkoutRequestHash(requestHash)
                .build();

        OrderResponseDTO existingDTO = new OrderResponseDTO();
        existingDTO.setExternalId(existingOrder.getExternalId());

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey)).thenReturn(Optional.of(existingOrder));
        when(orderMapper.toResponseDTO(existingOrder)).thenReturn(existingDTO);

        CheckoutResultDTO result = cartService.checkout(USER_EMAIL, null, DeliveryType.PICKUP, idempotencyKey);

        assertThat(result).isNotNull();
        assertThat(result.isReplay()).isTrue();
        assertThat(result.getOrder()).isEqualTo(existingDTO);
        verify(cartRepository, never()).findByUserForUpdate(any());
    }

    @Test
    void checkout_whenNewKeyAndCartIsEmpty_shouldThrowCartEmptyConflict() {
        String idempotencyKey = "key-new-empty-cart";

        CartEntity emptyCart = CartEntity.builder()
                .id(10L)
                .user(user)
                .cartItems(new ArrayList<>())
                .build();

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey)).thenReturn(Optional.empty());
        when(cartRepository.findByUserForUpdate(user)).thenReturn(Optional.of(emptyCart));

        assertThatThrownBy(() -> cartService.checkout(USER_EMAIL, null, DeliveryType.PICKUP, idempotencyKey))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Cart is empty");

        verify(orderService, never()).createFromCart(any(), any(), any(), any(), any(), any());
    }

    @Test
    void checkout_whenConcurrentRequestCreatedOrderWhileWaitingForCartLock_shouldReturnExistingOrder() {
        UUID addressId = UUID.randomUUID();
        String idempotencyKey = "key-concurrent-after-lock";
        String requestHash = CheckoutCanonicalPayload.computeHash(DeliveryType.DELIVERY, addressId);

        // Simula que el primer request ya vacio el carrito y commiteo su orden
        // mientras este request esperaba el lock pesimista.
        CartEntity emptyCart = CartEntity.builder()
                .id(10L)
                .user(user)
                .cartItems(new ArrayList<>())
                .build();

        OrderEntity existingOrder = OrderEntity.builder()
                .id(77L)
                .externalId(UUID.randomUUID())
                .user(user)
                .idempotencyKey(idempotencyKey)
                .checkoutRequestHash(requestHash)
                .status(OrderStatus.PENDING_PAYMENT)
                .build();

        OrderResponseDTO existingDTO = new OrderResponseDTO();
        existingDTO.setExternalId(existingOrder.getExternalId());

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existingOrder));
        when(cartRepository.findByUserForUpdate(user)).thenReturn(Optional.of(emptyCart));
        when(orderMapper.toResponseDTO(existingOrder)).thenReturn(existingDTO);

        CheckoutResultDTO result = cartService.checkout(USER_EMAIL, addressId, DeliveryType.DELIVERY, idempotencyKey);

        assertThat(result.isReplay()).isTrue();
        assertThat(result.getOrder()).isEqualTo(existingDTO);

        verify(orderService, never()).createFromCart(any(), any(), any(), any(), any(), any());
        verify(stockService, never()).lockVariantsForUpdate(any());
        verify(cartRepository, never()).save(any(CartEntity.class));
    }

    @Test
    void checkout_whenStockInsufficient_shouldPropagateExceptionAndRollback() {
        UUID addressId = UUID.randomUUID();
        String idempotencyKey = "key-stock-insufficient";
        String expectedHash = CheckoutCanonicalPayload.computeHash(DeliveryType.DELIVERY, addressId);

        UUID varId = UUID.randomUUID();
        ProductVariantEntity var = variant(varId, "750ml", "100.00", 1, true);

        CartEntity cart = CartEntity.builder()
                .id(10L)
                .user(user)
                .cartItems(new ArrayList<>(List.of(
                        CartItemEntity.builder().id(101L).productVariant(var).quantity(5).build()
                )))
                .build();

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey)).thenReturn(Optional.empty());
        when(cartRepository.findByUserForUpdate(user)).thenReturn(Optional.of(cart));

        assertThatThrownBy(() -> cartService.checkout(USER_EMAIL, addressId, DeliveryType.DELIVERY, idempotencyKey))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("No se puede finalizar la compra")
                .hasMessageContaining("Producto 750ml - 750ml")
                .hasMessageContaining("la cantidad solicitada es 5 y quedan 1");

        assertThat(cart.getCartItems()).isNotEmpty();
        verify(orderService, never()).createFromCart(any(), any(), any(), any(), any(), any());
        verify(cartRepository, never()).save(cart);
    }

    @Test
    void checkout_whenConcurrentRaceOnUniqueKey_shouldCatchConstraintAndReturnExistingOrder() {
        UUID addressId = UUID.randomUUID();
        String idempotencyKey = "key-race-001";
        String requestHash = CheckoutCanonicalPayload.computeHash(DeliveryType.DELIVERY, addressId);

        OrderEntity existingOrder = OrderEntity.builder()
                .id(99L)
                .externalId(UUID.randomUUID())
                .user(user)
                .idempotencyKey(idempotencyKey)
                .checkoutRequestHash(requestHash)
                .build();

        OrderResponseDTO existingDTO = new OrderResponseDTO();
        existingDTO.setExternalId(existingOrder.getExternalId());

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        // Primera busqueda: no existe todavia (carrera)
        // Segunda busqueda (post DataIntegrityViolationException): ya fue commiteada por el otro hilo
        when(orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existingOrder));

        when(orderMapper.toResponseDTO(existingOrder)).thenReturn(existingDTO);

        // Simulamos que la transaccion de checkout falla por la UNIQUE constraint.
        // La relectura posterior (nueva transaccion) debe poder ejecutarse.
        AtomicInteger transactionAttempts = new AtomicInteger(0);
        TransactionTemplate failingTemplate = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                if (transactionAttempts.getAndIncrement() == 0) {
                    throw new DataIntegrityViolationException(
                            "Duplicate entry '1-key-race-001' for key 'uk_orders_user_idempotency'");
                }
                return action.doInTransaction(null);
            }
        };
        cartService.setTransactionTemplate(failingTemplate);

        CheckoutResultDTO result = cartService.checkout(USER_EMAIL, addressId, DeliveryType.DELIVERY, idempotencyKey);

        assertThat(result).isNotNull();
        assertThat(result.isReplay()).isTrue();
        assertThat(result.getOrder()).isEqualTo(existingDTO);
    }

    @Test
    void checkout_whenTwoConcurrentRequestsWithSameKey_shouldSafelyProduceOnlyOneCreatedAndOneReplay() throws Exception {
        UUID addressId = UUID.randomUUID();
        String idempotencyKey = "key-concurrent-multi";
        String requestHash = CheckoutCanonicalPayload.computeHash(DeliveryType.DELIVERY, addressId);

        UUID varId = UUID.randomUUID();
        ProductVariantEntity var = variant(varId, "750ml", "100.00", 10, true);

        CartEntity cart = CartEntity.builder()
                .id(10L)
                .user(user)
                .cartItems(new ArrayList<>(List.of(
                        CartItemEntity.builder().id(101L).productVariant(var).quantity(2).build()
                )))
                .build();

        OrderEntity savedOrder = OrderEntity.builder()
                .id(100L)
                .externalId(UUID.randomUUID())
                .user(user)
                .idempotencyKey(idempotencyKey)
                .checkoutRequestHash(requestHash)
                .build();

        OrderResponseDTO orderDTO = new OrderResponseDTO();
        orderDTO.setExternalId(savedOrder.getExternalId());

        AtomicInteger executionCounter = new AtomicInteger(0);

        when(userRepository.findByEmail(USER_EMAIL)).thenReturn(Optional.of(user));
        when(cartRepository.findByUserForUpdate(user)).thenReturn(Optional.of(cart));
        when(orderMapper.toResponseDTO(savedOrder)).thenReturn(orderDTO);

        when(orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey)).thenAnswer(inv -> {
            if (executionCounter.get() > 0) {
                return Optional.of(savedOrder);
            }
            return Optional.empty();
        });

        when(orderService.createFromCart(any(), any(), any(), any(), any(), any())).thenAnswer(inv -> {
            executionCounter.incrementAndGet();
            return orderDTO;
        });

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch startLatch = new CountDownLatch(1);

        Future<CheckoutResultDTO> future1 = executor.submit(() -> {
            startLatch.await();
            return cartService.checkout(USER_EMAIL, addressId, DeliveryType.DELIVERY, idempotencyKey);
        });

        Future<CheckoutResultDTO> future2 = executor.submit(() -> {
            startLatch.await();
            // Leve defer para sincronizar con la ejecucion del primero
            Thread.sleep(10);
            return cartService.checkout(USER_EMAIL, addressId, DeliveryType.DELIVERY, idempotencyKey);
        });

        startLatch.countDown();

        CheckoutResultDTO res1 = future1.get(5, TimeUnit.SECONDS);
        CheckoutResultDTO res2 = future2.get(5, TimeUnit.SECONDS);

        executor.shutdown();

        // Exactamente una orden creada y la otra recuperada por replay
        List<CheckoutResultDTO> results = List.of(res1, res2);
        long replayCount = results.stream().filter(CheckoutResultDTO::isReplay).count();
        long newCount = results.stream().filter(r -> !r.isReplay()).count();

        assertThat(newCount).isEqualTo(1);
        assertThat(replayCount).isEqualTo(1);
        assertThat(executionCounter.get()).isEqualTo(1);
        verify(orderService, Mockito.times(1)).createFromCart(any(), any(), any(), any(), any(), any());
    }

    @Test
    void checkout_whenInvalidIdempotencyKey_shouldThrowBadRequest() {
        // Header nulo
        assertThatThrownBy(() -> cartService.checkout(USER_EMAIL, null, DeliveryType.PICKUP, null))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Idempotency-Key header is required");

        // Header vacio
        assertThatThrownBy(() -> cartService.checkout(USER_EMAIL, null, DeliveryType.PICKUP, "   "))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Idempotency-Key header is required");

        // Header mayor a 255 caracteres
        String longKey = "a".repeat(256);
        assertThatThrownBy(() -> cartService.checkout(USER_EMAIL, null, DeliveryType.PICKUP, longKey))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Idempotency-Key exceeds maximum length of 255 characters");
    }
}
