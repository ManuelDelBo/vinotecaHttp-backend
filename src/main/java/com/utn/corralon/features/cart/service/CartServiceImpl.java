package com.utn.corralon.features.cart.service;

import com.utn.corralon.config.AppTime;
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
import com.utn.corralon.features.cart_item.dto.CartItemRequestDTO;
import com.utn.corralon.features.cart_item.dto.CartItemResponseDTO;
import com.utn.corralon.features.cart_item.dto.CartItemQuantityUpdateDTO;
import com.utn.corralon.features.cart_item.entity.CartItemEntity;
import com.utn.corralon.features.order.dto.OrderResponseDTO;
import com.utn.corralon.features.order.entity.OrderEntity;
import com.utn.corralon.features.order.enums.DeliveryType;
import com.utn.corralon.features.order.enums.OrderStatus;
import com.utn.corralon.features.order.mapper.OrderMapper;
import com.utn.corralon.features.order.repository.OrderRepository;
import com.utn.corralon.features.order.service.OrderService;
import com.utn.corralon.features.order.util.CheckoutCanonicalPayload;
import com.utn.corralon.features.order.util.OrderExpirationPolicy;
import com.utn.corralon.features.pricing.engine.PriceQuote;
import com.utn.corralon.features.pricing.service.PricingService;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.productVariant.repository.ProductVariantRepository;
import com.utn.corralon.features.stockMovement.service.IStockService;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.repository.UserRepository;
import org.modelmapper.ModelMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.Map;

@Service
public class CartServiceImpl implements ICartService {

    private final CartRepository cartRepository;
    private final UserRepository userRepository;
    private final ProductVariantRepository productVariantRepository;
    private final ModelMapper modelMapper;
    private final OrderService orderService;
    private final PricingService pricingService;
    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private static final String QUOTE = "\"";

    private final PlatformTransactionManager transactionManager;
    private final IStockService stockService;
    private TransactionTemplate transactionTemplate;

    public CartServiceImpl(
            CartRepository cartRepository,
            UserRepository userRepository,
            ProductVariantRepository productVariantRepository,
            ModelMapper modelMapper,
            OrderService orderService,
            PricingService pricingService,
            OrderRepository orderRepository,
            OrderMapper orderMapper,
            PlatformTransactionManager transactionManager,
            IStockService stockService) {
        this.stockService = stockService;
        this.cartRepository = cartRepository;
        this.userRepository = userRepository;
        this.productVariantRepository = productVariantRepository;
        this.modelMapper = modelMapper;
        this.orderService = orderService;
        this.pricingService = pricingService;
        this.orderRepository = orderRepository;
        this.orderMapper = orderMapper;
        this.transactionManager = transactionManager;
        this.transactionTemplate = transactionManager != null ? new TransactionTemplate(transactionManager) : null;
    }

    // Visible para tests unitarios
    void setTransactionTemplate(TransactionTemplate transactionTemplate) {
        this.transactionTemplate = transactionTemplate;
    }

    protected TransactionTemplate getTransactionTemplate() {
        if (this.transactionTemplate != null) {
            return this.transactionTemplate;
        }
        if (this.transactionManager != null) {
            this.transactionTemplate = new TransactionTemplate(this.transactionManager);
            return this.transactionTemplate;
        }
        return new TransactionTemplate();
    }

    @Transactional
    @Override
    public CartResponseDTO createOrUpdateCart(String username, CartRequestDTO cartRequest) {
        UserEntity user = getActiveUser(username);

        validateNoDuplicateVariants(cartRequest);

        CartEntity cart = cartRepository.findByUser(user)
                .orElseGet(() -> CartEntity.builder()
                        .user(user)
                        .cartItems(new ArrayList<>())
                        .build());

        // Mapear los ítems entrantes de la solicitud para una búsqueda eficiente
        Map<UUID, CartItemRequestDTO> incomingItemsMap = cartRequest.getItems().stream()
                .collect(Collectors.toMap(
                        CartItemRequestDTO::getProductVariantId,
                        item -> item
                ));

        // Lista para almacenar los ítems que deben ser eliminados del carrito
        List<CartItemEntity> itemsToRemove = new ArrayList<>();

        // Procesar ítems existentes: actualizar o marcar para eliminación
        for (CartItemEntity existingItem : new ArrayList<>(cart.getCartItems())) {
            UUID productVariantId = existingItem.getProductVariant().getExternalId();
            CartItemRequestDTO incomingItemRequest = incomingItemsMap.get(productVariantId);

            if (incomingItemRequest != null) {
                int newQuantity = requireValidQuantity(incomingItemRequest.getQuantity());

                // Un ítem que ya estaba en el carrito solo se revalida si se
                // piden más unidades. Así, una variante que se deshabilitó
                // después de agregarla no impide modificar el resto del
                // carrito: queda marcada como no disponible hasta que el
                // cliente la quite.
                if (newQuantity > existingItem.getQuantity()) {
                    ensureCanBePurchased(existingItem.getProductVariant(), newQuantity);
                }

                existingItem.setQuantity(newQuantity);
                incomingItemsMap.remove(productVariantId);
            } else {
                itemsToRemove.add(existingItem);
            }
        }

        // Eliminar ítems marcados
        for (CartItemEntity item : itemsToRemove) {
            cart.removeCartItem(item);
        }

        // Añadir nuevos ítems (los que quedan en incomingItemsMap)
        for (CartItemRequestDTO newItemRequest : incomingItemsMap.values()) {
            ProductVariantEntity productVariant = productVariantRepository.findByExternalId(
                            newItemRequest.getProductVariantId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "ProductVariant not found with ID: ",
                            newItemRequest.getProductVariantId()));

            int quantity = requireValidQuantity(newItemRequest.getQuantity());
            ensureCanBePurchased(productVariant, quantity);

            CartItemEntity newCartItem = CartItemEntity.builder()
                    .productVariant(productVariant)
                    .quantity(quantity)
                    .build();

            cart.addCartItem(newCartItem);
        }

        CartEntity savedCart = cartRepository.save(cart);

        return mapCartToResponseDTO(savedCart);
    }

    @Transactional
    @Override
    public CartResponseDTO addCartItem(String username, CartItemRequestDTO request) {
        UserEntity user = getActiveUser(username);

        CartEntity cart = cartRepository.findByUser(user)
                .orElseGet(() -> CartEntity.builder()
                        .user(user)
                        .cartItems(new ArrayList<>())
                        .build());

        UUID productVariantId = request.getProductVariantId();
        int quantityToAdd = requireValidQuantity(request.getQuantity());

        ProductVariantEntity productVariant = productVariantRepository.findByExternalId(productVariantId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "ProductVariant not found with ID: ", productVariantId));

        CartItemEntity existingItem = cart.getCartItems().stream()
                .filter(item -> item.getProductVariant().getExternalId().equals(productVariantId))
                .findFirst()
                .orElse(null);

        int newQuantity = (existingItem != null ? existingItem.getQuantity() : 0) + quantityToAdd;

        // Solo se valida la variante que se está agregando. Los demás ítems
        // del carrito (aunque alguno ya no esté disponible) no se tocan.
        ensureCanBePurchased(productVariant, newQuantity);

        if (existingItem != null) {
            existingItem.setQuantity(newQuantity);
        } else {
            cart.addCartItem(CartItemEntity.builder()
                    .productVariant(productVariant)
                    .quantity(newQuantity)
                    .build());
        }

        CartEntity savedCart = cartRepository.save(cart);

        return mapCartToResponseDTO(savedCart);
    }

    @Transactional
    @Override
    public CartResponseDTO updateCartItemQuantity(
            String username,
            UUID productVariantId,
            CartItemQuantityUpdateDTO updateDTO) {

        UserEntity user = getActiveUser(username);

        CartEntity cart = cartRepository.findByUser(user)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Cart not found for user: ", username));

        // Buscar el CartItemEntity específico
        CartItemEntity cartItemToUpdate = cart.getCartItems().stream()
                .filter(item -> item.getProductVariant().getExternalId().equals(productVariantId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Cart item for product variant not found with ID: ", productVariantId));

        // La cantidad mínima es 1. Un valor menor es un error: no se
        // convierte en otra cantidad ni elimina el ítem (para eso existe
        // removeCartItem).
        int newQuantity = requireValidQuantity(updateDTO.getQuantity());

        ensureCanBePurchased(cartItemToUpdate.getProductVariant(), newQuantity);

        cartItemToUpdate.setQuantity(newQuantity);

        CartEntity savedCart = cartRepository.save(cart);

        return mapCartToResponseDTO(savedCart);
    }

    @Transactional(readOnly = true)
    @Override
    public CartResponseDTO getCart(String username) {
        UserEntity user = getActiveUser(username);

        CartEntity cart = cartRepository.findByUser(user)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Cart not found for user: ", username));

        return mapCartToResponseDTO(cart);
    }

    @Transactional
    @Override
    public void clearCart(String username) {
        UserEntity user = getActiveUser(username);

        CartEntity cart = cartRepository.findByUser(user)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Cart not found for user: ", username));

        if (!cart.getCartItems().isEmpty()) {
            cart.getCartItems().clear();
            cartRepository.save(cart);
        }
    }

    private CartResponseDTO mapCartToResponseDTO(CartEntity cart) {
        CartResponseDTO responseDTO = modelMapper.map(cart, CartResponseDTO.class);

        responseDTO.setExternalId(cart.getExternalId());
        responseDTO.setUserExternalId(
                cart.getUser() != null ? cart.getUser().getExternalId() : null);
        responseDTO.setLastUpdated(cart.getLastUpdated());

        // Una sola cotizacion por lote para todo el carrito (promociones leidas una vez y un solo "ahora"): el
        // mismo calculo que usa el checkout.
        List<CartItemEntity> entities = cart.getCartItems();
        List<PriceQuote> quotes = quoteLines(entities);

        List<CartItemResponseDTO> itemDTOs = new ArrayList<>();

        for (int index = 0; index < entities.size(); index++) {
            CartItemEntity cartItemEntity = entities.get(index);

            CartItemResponseDTO itemResponseDTO = modelMapper.map(
                    cartItemEntity, CartItemResponseDTO.class);

            ProductVariantEntity productVariant = cartItemEntity.getProductVariant();

            itemResponseDTO.setCartExternalId(cart.getExternalId());
            itemResponseDTO.setProductName(productVariant.getProduct().getName());
            itemResponseDTO.setVariantAttribute(productVariant.getAttribute());
            itemResponseDTO.setProductVariantExternalId(productVariant.getExternalId());

            CartPricing.applyQuote(itemResponseDTO, quotes.get(index));

            CartItemAvailability availability =
                    availabilityOf(productVariant, cartItemEntity.getQuantity());

            itemResponseDTO.setAvailability(availability);
            itemResponseDTO.setAvailable(availability == CartItemAvailability.AVAILABLE);
            itemResponseDTO.setAvailableStock(purchasableStock(productVariant));

            itemDTOs.add(itemResponseDTO);
        }

        responseDTO.setCartItems(itemDTOs);

        // Los totales solo cuentan lo que hoy se puede comprar.
        CartPricing.applyTotals(responseDTO, itemDTOs);

        responseDTO.setPurchasable(!itemDTOs.isEmpty()
                && itemDTOs.stream().allMatch(item -> Boolean.TRUE.equals(item.getAvailable())));

        return responseDTO;
    }

    // -------------------------------------------------------------------------
    // Disponibilidad: única definición de "se puede comprar", usada al agregar,
    // al cambiar cantidades, al mostrar el carrito y al iniciar el checkout.
    // -------------------------------------------------------------------------

    private CartItemAvailability availabilityOf(ProductVariantEntity variant, int quantity) {
        return CartAvailabilityRules.availabilityOf(variant, quantity);
    }

    private int purchasableStock(ProductVariantEntity variant) {
        return CartAvailabilityRules.purchasableStock(variant);
    }

    /** Cotiza las lineas del carrito (una cotizacion por linea, en el mismo orden) con una sola lectura de promociones. */
    private List<PriceQuote> quoteLines(List<CartItemEntity> items) {
        List<PriceQuote> quotes = pricingService.quoteAll(items.stream()
                .map(item -> new PricingService.QuoteRequest(item.getProductVariant(), item.getQuantity()))
                .toList());

        if (quotes == null || quotes.size() != items.size()) {
            throw new IllegalStateException("El motor de precios no devolvio una cotizacion por cada linea del carrito.");
        }

        return quotes;
    }

    /** Mensaje para el cliente si la variante no se puede comprar, o null si se puede. */
    private String unavailabilityMessage(ProductVariantEntity variant, int quantity) {
        String label = QUOTE + describe(variant) + QUOTE;

        return switch (availabilityOf(variant, quantity)) {
            case AVAILABLE -> null;
            case VARIANT_INACTIVE, PRODUCT_INACTIVE ->
                    label + " ya no está disponible para la venta.";
            case OUT_OF_STOCK ->
                    label + " no tiene stock disponible.";
            case INSUFFICIENT_STOCK ->
                    "No hay stock suficiente de " + label + ": la cantidad solicitada es "
                            + quantity + " y quedan " + variant.getStock() + ".";
        };
    }

    private void ensureCanBePurchased(ProductVariantEntity variant, int quantity) {
        CartItemAvailability availability = availabilityOf(variant, quantity);

        if (availability == CartItemAvailability.AVAILABLE) {
            return;
        }

        String message = unavailabilityMessage(variant, quantity);

        if (availability == CartItemAvailability.OUT_OF_STOCK
                || availability == CartItemAvailability.INSUFFICIENT_STOCK) {
            throw new StockInsufficientException(message);
        }

        throw new BusinessRuleException(message);
    }

    /** El checkout exige que todos los ítems del carrito estén disponibles. */
    private void ensureCartIsPurchasable(CartEntity cart) {
        List<String> problems = cart.getCartItems().stream()
                .map(item -> unavailabilityMessage(item.getProductVariant(), item.getQuantity()))
                .filter(Objects::nonNull)
                .toList();

        if (!problems.isEmpty()) {
            throw new BusinessRuleException(
                    "No se puede finalizar la compra. " + String.join(" ", problems)
                            + " Quitá o ajustá esos productos en el carrito.");
        }
    }

    private String describe(ProductVariantEntity variant) {
        return CartAvailabilityRules.describe(variant);
    }

    private int requireValidQuantity(Integer quantity) {
        if (quantity == null || quantity < 1) {
            throw new BadRequestException("La cantidad mínima es 1.");
        }

        return quantity;
    }

    private UserEntity getActiveUser(String username) {
        UserEntity user = userRepository.findByEmail(username)
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found: ", username));

        if (!user.getActive()) {
            throw new BusinessRuleException("User is inactive");
        }

        return user;
    }

    private void validateNoDuplicateVariants(CartRequestDTO cartRequest) {
        if (cartRequest == null || cartRequest.getItems() == null) {
            return;
        }

        Set<UUID> variantIds = new HashSet<>();

        for (CartItemRequestDTO item : cartRequest.getItems()) {
            if (item == null || item.getProductVariantId() == null) {
                throw new BadRequestException("Product variant ID cannot be null.");
            }

            if (!variantIds.add(item.getProductVariantId())) {
                throw new BadRequestException(
                        "Duplicate product variant ID in cart: "
                                + item.getProductVariantId());
            }
        }
    }

    @Transactional
    @Override
    public CartResponseDTO removeCartItem(String username, UUID productVariantId) {
        UserEntity user = getActiveUser(username);

        CartEntity cart = cartRepository.findByUser(user)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Cart not found for user: ", username));

        CartItemEntity cartItemToRemove = cart.getCartItems().stream()
                .filter(item -> item.getProductVariant().getExternalId().equals(productVariantId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Cart item for product variant not found with ID: ", productVariantId));

        cart.removeCartItem(cartItemToRemove);

        CartEntity savedCart = cartRepository.save(cart);

        return mapCartToResponseDTO(savedCart);
    }

    @Override
    public CartEntity getCartEntity(String username) {
        UserEntity user = getActiveUser(username);

        return cartRepository.findByUser(user)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Cart not found for user: ", username));
    }

    @Override
    public OrderResponseDTO checkout(
            String username,
            UUID addressId,
            DeliveryType deliveryType) {
        // Compatibilidad: delega en el checkout idempotente, que administra
        // la transaccion y los locks pesimistas.
        return checkout(username, addressId, deliveryType, UUID.randomUUID().toString()).getOrder();
    }

    @Override
    public CheckoutResultDTO checkout(
            String username,
            UUID addressId,
            DeliveryType deliveryType,
            String idempotencyKey) {
        return checkout(username, addressId, deliveryType, idempotencyKey, null);
    }

    @Override
    public CheckoutResultDTO checkout(
            String username,
            UUID addressId,
            DeliveryType deliveryType,
            String idempotencyKey,
            BigDecimal expectedTotal) {

        validateIdempotencyKey(idempotencyKey);
        validateExpectedTotal(expectedTotal);
        UserEntity user = getActiveUser(username);
        String requestHash = CheckoutCanonicalPayload.computeHash(deliveryType, addressId);

        // 1. Idempotencia: buscar primero si existe un pedido para el usuario y esa clave,
        // incluso si el carrito ya esta vacio.
        Optional<OrderEntity> existingOrderOpt = orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey);
        if (existingOrderOpt.isPresent()) {
            return resolveExistingOrder(existingOrderOpt.get(), requestHash);
        }

        // 2. Ejecutar checkout dentro de una transaccion con locks pesimistas
        try {
            TransactionTemplate template = getTransactionTemplate();
            return template.execute(status -> {
                // Bloqueo pesimista sobre el carrito
                CartEntity cart = cartRepository.findByUserForUpdate(user)
                        .orElseThrow(() -> new ResourceNotFoundException("Cart not found for user: ", username));

                // Revalidacion de idempotencia DESPUES de adquirir el lock:
                // otra solicitud concurrente con la misma clave pudo haber
                // creado la orden y vaciado el carrito mientras esperabamos.
                Optional<OrderEntity> concurrentOrder = orderRepository
                        .findByUserAndIdempotencyKey(user, idempotencyKey);
                if (concurrentOrder.isPresent()) {
                    return resolveExistingOrder(concurrentOrder.get(), requestHash);
                }

                if (cart.getCartItems() == null || cart.getCartItems().isEmpty()) {
                    throw new BusinessRuleException("Cart is empty");
                }

                // Limite de pedidos pendientes. Se controla aca, con el lock
                // del carrito ya tomado: dos confirmaciones simultaneas del
                // mismo cliente quedan en fila y la segunda ve el pedido que
                // creo la primera. Va despues de resolver los reintentos
                // idempotentes (que devuelven el pedido ya creado y no
                // generan uno nuevo) y antes de tocar stock.
                ensurePendingOrderLimitNotReached(user);

                // Bloquear las variantes involucradas en orden deterministico
                lockVariantsInDeterministicOrder(cart);

                // Con el estado ya confirmado bajo lock: si algun item no se
                // puede comprar, se informa cual antes de crear el pedido.
                ensureCartIsPurchasable(cart);

                // UNA sola cotizacion del carrito (las mismas que muestra el carrito): lo que se compara con el total que
                // el cliente estaba viendo es exactamente lo que se guarda en el pedido. Si no coincide no se crea el
                // pedido, no se descuenta stock y el carrito queda como estaba.
                List<PriceQuote> quotes = quoteLines(cart.getCartItems());
                BigDecimal currentTotal = CartPricing.finalTotal(quotes);

                if (expectedTotal != null && expectedTotal.compareTo(currentTotal) != 0) {
                    throw new CheckoutPriceChangedException(expectedTotal, currentTotal);
                }

                // Crear orden con idempotencia y descontar stock
                OrderResponseDTO orderResponse = orderService.createFromCart(
                        cart, addressId, deliveryType, idempotencyKey, requestHash, quotes);

                // Vaciar el carrito
                cart.getCartItems().clear();
                cartRepository.save(cart);

                return new CheckoutResultDTO(orderResponse, false);
            });
        } catch (DataIntegrityViolationException ex) {
            // Carrera concurrente en UNIQUE KEY (user_id, idempotency_key): releer y resolver
            return orderRepository.findByUserAndIdempotencyKey(user, idempotencyKey)
                    .map(order -> resolveExistingOrder(order, requestHash))
                    .orElseThrow(() -> ex);
        }
    }

    private void ensurePendingOrderLimitNotReached(UserEntity user) {
        long pendingOrders = orderRepository.countPayableByUser(
                user, OrderStatus.PENDING_PAYMENT, AppTime.now());

        if (pendingOrders >= OrderExpirationPolicy.MAX_PENDING_ORDERS) {
            throw new BusinessRuleException(
                    "Ya tenés " + pendingOrders + " órdenes pendientes de pago, que es el máximo permitido. "
                            + "Pagá o cancelá alguna antes de generar una nueva.");
        }
    }

    /** expectedTotal es opcional; si viene, tiene que ser un importe valido (no negativo, hasta 2 decimales). */
    private void validateExpectedTotal(BigDecimal expectedTotal) {
        if (expectedTotal == null) {
            return;
        }

        if (expectedTotal.signum() < 0) {
            throw new BadRequestException("expectedTotal no puede ser negativo.");
        }

        if (expectedTotal.stripTrailingZeros().scale() > 2) {
            throw new BadRequestException("expectedTotal admite hasta 2 decimales.");
        }
    }

    private void validateIdempotencyKey(String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.trim().isEmpty()) {
            throw new BadRequestException("Idempotency-Key header is required");
        }
        if (idempotencyKey.length() > 255) {
            throw new BadRequestException("Idempotency-Key exceeds maximum length of 255 characters");
        }
    }

    private CheckoutResultDTO resolveExistingOrder(OrderEntity order, String requestHash) {
        if (!requestHash.equals(order.getCheckoutRequestHash())) {
            throw new BusinessRuleException("Idempotency-Key already used with different checkout parameters");
        }

        // El repositorio carga anticipadamente items, user y address para que
        // el mapeo no dependa del contexto web (OSIV) ni de una sesion abierta.
        return new CheckoutResultDTO(orderMapper.toResponseDTO(order), true);
    }

    private void lockVariantsInDeterministicOrder(CartEntity cart) {
        List<UUID> variantIds = cart.getCartItems().stream()
                .map(item -> item.getProductVariant().getExternalId())
                .toList();

        // StockService ordena los IDs, toma el lock y relee cada variante bajo
        // ese lock: a partir de aca stock, precio y estado son los confirmados.
        stockService.lockVariantsForUpdate(variantIds);
    }
}