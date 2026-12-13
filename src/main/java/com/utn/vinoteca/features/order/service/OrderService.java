package com.utn.vinoteca.features.order.service;

import com.utn.vinoteca.features.order.dto.PaymentReviewState;
import java.util.Map;
import com.utn.vinoteca.features.order.dto.OrderListingFilter;
import com.utn.vinoteca.features.order.specification.OrderListingSpecification;
import com.utn.vinoteca.features.notifications.service.CustomerNotifier;
import com.utn.vinoteca.features.promotion.repository.PromotionRepository;
import com.utn.vinoteca.config.AppTime;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.vinoteca.config.PageRequests;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.exception.UnauthorizedException;
import com.utn.vinoteca.features.auth.CredentialsEntity;
import com.utn.vinoteca.features.auth.CredentialsRepository;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.address.entity.AddressEntity;
import com.utn.vinoteca.features.address.repository.AddressRepository;
import com.utn.vinoteca.features.address.service.AddressLocationRules;
import com.utn.vinoteca.features.cart.entity.CartEntity;
import com.utn.vinoteca.features.cart_item.entity.CartItemEntity;
import com.utn.vinoteca.features.pricing.engine.PriceQuote;
import com.utn.vinoteca.features.cart.repository.CartRepository;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.order.dto.OrderAdminResponseDTO;
import com.utn.vinoteca.features.order.enums.CancellationReason;
import com.utn.vinoteca.features.order.enums.DeliveryType;
import com.utn.vinoteca.features.order.enums.OrderStatus;
import com.utn.vinoteca.features.order.dto.OrderResponseDTO;
import com.utn.vinoteca.features.order.dto.OrderSummaryDTO;
import com.utn.vinoteca.features.order.entity.OrderEntity;
import com.utn.vinoteca.features.order.mapper.OrderMapper;
import com.utn.vinoteca.features.order.repository.OrderRepository;
import com.utn.vinoteca.features.orderItem.entity.OrderItemEntity;
import com.utn.vinoteca.features.orderItem.mapper.OrderItemMapper;
import com.utn.vinoteca.features.pricing.service.PricingService;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.stockMovement.service.IStockService;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class OrderService implements IOrderService {

    /** Los mas recientes primero; el id desempata para que las paginas no se solapen. */
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;
    private final com.utn.vinoteca.features.payment.mercadopago.MercadoPagoReviewStatus paymentReviews;
    private final OrderItemMapper orderItemMapper;
    private final UserRepository userRepository;
    private final CredentialsRepository credentialsRepository;
    private final AddressRepository addressRepository;
    private final CartRepository cartRepository;
    private final IStockService stockService;
    private final IEmailService emailService;
    private final PricingService pricingService;
    private final IOrderLifecycleService orderLifecycleService;
    private final CustomerNotifier customerNotifier;
    private final PromotionRepository promotionRepository;

    @Override
    @Transactional
    public OrderResponseDTO createFromCart(CartEntity cart, UUID addressId, DeliveryType deliveryType) {
        return createFromCart(cart, addressId, deliveryType, null, null);
    }

    @Override
    @Transactional
    public OrderResponseDTO createFromCart(
            CartEntity cart,
            UUID addressId,
            DeliveryType deliveryType,
            String idempotencyKey,
            String checkoutRequestHash) {
        // Sin cotizaciones previas (llamadas que no pasan por el checkout): se cotiza ahora con el mismo motor.
        List<PriceQuote> quotes = pricingService.quoteAll(cart.getCartItems().stream()
                .map(item -> new PricingService.QuoteRequest(item.getProductVariant(), item.getQuantity()))
                .toList());

        return createFromCart(cart, addressId, deliveryType, idempotencyKey, checkoutRequestHash, quotes);
    }

    @Override
    @Transactional
    public OrderResponseDTO createFromCart(
            CartEntity cart,
            UUID addressId,
            DeliveryType deliveryType,
            String idempotencyKey,
            String checkoutRequestHash,
            List<PriceQuote> quotes) {

        validateCheckoutInput(cart, addressId, deliveryType);

        AddressEntity address = deliveryType == DeliveryType.DELIVERY
                ? resolveDeliveryAddress(cart, addressId)
                : null;

        OrderEntity order = orderMapper.toEntity(cart.getUser(), address, deliveryType);
        order.setIdempotencyKey(idempotencyKey);
        order.setCheckoutRequestHash(checkoutRequestHash);

        if (address != null) {
            copyDeliverySnapshot(order, address);
        }

        addPricedItems(order, cart.getCartItems(), quotes);

        OrderEntity savedOrder = orderRepository.save(order);
        orderRepository.flush();
        discountStock(savedOrder);

        OrderResponseDTO responseDTO = orderMapper.toResponseDTO(savedOrder);

        // Pedido y descuento de stock van en una sola transaccion: si algo falla no queda un pedido sin stock
        // descontado. El correo y el aviso interno se registran para despues del commit, asi que un rollback no los envia.
        emailService.sendOrderCreatedEmail(
                cart.getUser().getEmail(),
                cart.getUser().getName(),
                responseDTO
        );
        customerNotifier.orderCreated(savedOrder);

        return responseDTO;
    }

    private void validateCheckoutInput(CartEntity cart, UUID addressId, DeliveryType deliveryType) {
        if (deliveryType == null) {
            throw new BusinessRuleException("Elegí cómo querés recibir el pedido.");
        }

        if (cart.getCartItems().isEmpty()) {
            throw new BusinessRuleException("El carrito está vacío.");
        }

        if (deliveryType == DeliveryType.DELIVERY && addressId == null) {
            throw new BusinessRuleException("Elegí una dirección para el envío.");
        }

        if (deliveryType == DeliveryType.PICKUP && addressId != null) {
            throw new BusinessRuleException("El retiro en tienda no lleva dirección.");
        }
    }

    private AddressEntity resolveDeliveryAddress(CartEntity cart, UUID addressId) {
        AddressEntity address = addressRepository.findByExternalId(addressId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Address not found with ID: ", addressId)
                );

        if (!address.getUser().getExternalId()
                .equals(cart.getUser().getExternalId())) {
            throw new BusinessRuleException("La dirección elegida no pertenece a tu cuenta.");
        }

        if (!AddressLocationRules.isDeliverable(address)) {
            throw new BusinessRuleException(AddressLocationRules.NOT_DELIVERABLE);
        }

        return address;
    }

    /** El pedido conserva una copia de la direccion: editar o borrar la direccion despues no lo altera. */
    private void copyDeliverySnapshot(OrderEntity order, AddressEntity address) {
        order.setDeliveryStreet(address.getStreet());
        order.setDeliveryStreetNumber(address.getStreetNumber());
        order.setDeliveryFloor(address.getFloor());
        order.setDeliveryApartmentNumber(address.getApartmentNumber());
        order.setDeliveryCity(address.getCity());
        order.setDeliveryZipCode(address.getZipCode());
        order.setDeliveryProvince(address.getProvince());
        order.setDeliveryCountryCode(address.getCountryCode());
        order.setDeliveryLatitude(address.getLatitude());
        order.setDeliveryLongitude(address.getLongitude());
    }

    /**
     * El precio de cada linea sale de la cotizacion recibida (la MISMA que se comparo con expectedTotal): aca no se
     * vuelve a calcular nada. subtotal es el importe final y autoritativo; unit_price es el unitario efectivo.
     */
    private void addPricedItems(OrderEntity order, List<CartItemEntity> cartItems, List<PriceQuote> quotes) {
        if (quotes == null || quotes.size() != cartItems.size()) {
            throw new IllegalStateException("Hace falta una cotizacion por cada linea del carrito.");
        }

        List<OrderItemEntity> items = new ArrayList<>();
        BigDecimal itemsOriginalTotal = BigDecimal.ZERO;
        BigDecimal promotionsDiscountTotal = BigDecimal.ZERO;

        for (int index = 0; index < cartItems.size(); index++) {
            CartItemEntity cartItem = cartItems.get(index);
            PriceQuote quote = quotes.get(index);

            ProductVariantEntity variant = cartItem.getProductVariant();

            if (!Boolean.TRUE.equals(variant.getActive())) {
                throw new BusinessRuleException("Uno de los productos ya no está disponible.");
            }

            OrderItemEntity orderItem = orderItemMapper.toEntity(
                    order, variant, cartItem.getQuantity(), quote.effectiveUnitPrice(), quote.finalTotal());

            orderItem.captureCatalog(variant.getProduct(), order.getCreatedAt());
            orderItem.setVariantAttributeSnapshot(variant.getAttribute());

            // Desglose congelado: precio de lista, descuento, origen y promocion (nombre y detalle como texto).
            orderItem.setOriginalUnitPrice(quote.originalUnitPrice());
            orderItem.setDiscountAmount(quote.discountAmount());
            orderItem.setPriceSource(quote.source());

            if (quote.promotion() != null) {
                orderItem.setPromotionId(quote.promotion().id());
                orderItem.setPromotionNameSnapshot(quote.promotion().name());
                orderItem.setPromotionDetailSnapshot(quote.promotion().detail());
                promotionRepository.findById(quote.promotion().id())
                        .ifPresent(promotion -> orderItem.captureCampaign(promotion.getCampaign()));
            }

            // promotion_id solo con origen PROMOTION y los importes cierran (la base no puede exigir lo primero).
            orderItem.assertPriceBreakdownIsConsistent();

            items.add(orderItem);
            itemsOriginalTotal = itemsOriginalTotal.add(quote.originalTotal());
            promotionsDiscountTotal = promotionsDiscountTotal.add(quote.discountAmount());
        }

        BigDecimal total = items.stream()
                .map(OrderItemEntity::getSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        order.setItems(items);
        order.setItemsOriginalTotal(itemsOriginalTotal);
        order.setPromotionsDiscountTotal(promotionsDiscountTotal);
        order.setTotal(total);
    }

    /** Con el pedido y sus items ya persistidos, cada descuento de stock queda trazado con orderId y orderItemId. */
    private void discountStock(OrderEntity savedOrder) {
        for (OrderItemEntity item : savedOrder.getItems()) {
            ProductVariantEntity sold = stockService.registerSale(
                    item.getProductVariant().getExternalId(),
                    item.getQuantity(),
                    savedOrder.getId(),
                    item.getId(),
                    savedOrder.getUser().getId(),
                    "Stock discounted by order creation"
            );
            // Costo historico de la linea: el promedio con el que salio la mercaderia (null si no se conocia).
            item.setUnitCost(sold.getAverageCost());
            item.setUnitCostSource(sold.getCostSource());
        }
    }

    @Override
    public Page<OrderAdminResponseDTO> getAll(OrderListingFilter filter, Pageable pageable) {

        Page<OrderAdminResponseDTO> page = orderRepository.findAll(OrderListingSpecification.of(filter, null),
                        PageRequests.of(pageable, OrderListingSpecification.sort(filter.order())))
                .map(orderMapper::toAdminResponse);
        withPaymentReview(page.getContent(), OrderAdminResponseDTO::getExternalId,
                OrderAdminResponseDTO::setPaymentReview);
        return page;
    }

    @Override
    public OrderResponseDTO getByExternalId(UUID externalId, String username) {

        OrderEntity order = orderRepository
                .findByExternalId(externalId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("No encontramos el pedido: ", externalId));

        CredentialsEntity credentials = credentialsRepository
                .findByUsername(username)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Credentials not found id: ", externalId));

        boolean isAdminOrEmployee = credentials.getRoles().stream()
                .anyMatch(r -> r.getRole() == Roles.ROLE_ADMIN
                        || r.getRole() == Roles.ROLE_EMPLOYEE);

        if (!isAdminOrEmployee &&
                !order.getUser().getEmail().equals(username)) {
            throw new UnauthorizedException("Solo podés ver tus propios pedidos.");
        }

        OrderResponseDTO dto = orderMapper.toResponseDTO(order);
        withPaymentReview(List.of(dto), OrderResponseDTO::getExternalId, OrderResponseDTO::setPaymentReview);
        return dto;
    }

    @Override
    public Page<OrderSummaryDTO> getOrdersByUser(String username, Pageable pageable) {

        UserEntity user = userRepository.findByEmail(username)
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found", username));

        Page<OrderSummaryDTO> page = orderRepository
                .findByUser_ExternalId(user.getExternalId(), PageRequests.of(pageable, NEWEST_FIRST))
                .map(orderMapper::toSummary);
        withPaymentReview(page.getContent(), OrderSummaryDTO::getExternalId, OrderSummaryDTO::setPaymentReview);
        return page;
    }

    @Override
    public List<OrderResponseDTO> getPendingOrdersByUser(String username) {

        UserEntity user = userRepository.findByEmail(username)
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found", username));

        List<OrderResponseDTO> pending = orderRepository
                .findPayableByUser(user, OrderStatus.PENDING_PAYMENT, AppTime.now())
                .stream()
                .map(orderMapper::toResponseDTO)
                .toList();
        withPaymentReview(pending, OrderResponseDTO::getExternalId, OrderResponseDTO::setPaymentReview);
        return pending;
    }

    @Override
    public OrderAdminResponseDTO getAdminOrder(UUID externalId) {

        OrderEntity order = findOrder(externalId);

        OrderAdminResponseDTO dto = orderMapper.toAdminResponse(order);
        withPaymentReview(List.of(dto), OrderAdminResponseDTO::getExternalId, OrderAdminResponseDTO::setPaymentReview);
        return dto;
    }

    /** Marca los pedidos con un cobro en revision: una sola consulta para toda la pagina. */
    private <T> void withPaymentReview(List<T> orders, java.util.function.Function<T, UUID> id,
                                       java.util.function.BiConsumer<T, PaymentReviewState> mark) {
        Map<UUID, PaymentReviewState> states = paymentReviews.of(orders.stream().map(id).toList());
        orders.forEach(order -> mark.accept(order, states.get(id.apply(order))));
    }

    private OrderEntity findOrder(UUID externalId) {

        return orderRepository
                .findByExternalId(externalId)
                .orElseThrow(() -> new ResourceNotFoundException("No encontramos el pedido: ", externalId));
    }

    @Override
    // READ_COMMITTED: aca se lee antes de bloquear el pedido. Con el aislamiento por defecto de MySQL, lo leido despues
    // del bloqueo seria la foto anterior y no veria un aviso de transferencia recien confirmado.
    @org.springframework.transaction.annotation.Transactional(
            isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void cancelOrder(UUID externalId, String username) {
        cancelOrder(externalId, username, null);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(
            isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public void cancelOrder(UUID externalId, String username, String note) {

        // Se consulta solo el email del dueño para autorizar. El pedido se
        // carga con lock dentro de OrderLifecycleService, evitando reutilizar
        // una entidad potencialmente desactualizada.
        String ownerEmail = orderRepository
                .findOwnerEmailByExternalId(externalId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("No encontramos el pedido: ", externalId));

        CredentialsEntity credentials = credentialsRepository
                .findByUsername(username)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Credentials not found id: ", externalId));

        boolean isAdminOrEmployee = credentials.getRoles().stream()
                .anyMatch(r -> r.getRole() == Roles.ROLE_ADMIN
                        || r.getRole() == Roles.ROLE_EMPLOYEE);

        boolean isCustomer = credentials.getRoles().stream()
                .anyMatch(r -> r.getRole() == Roles.ROLE_CUSTOMER);

        if (isCustomer && !isAdminOrEmployee) {
            if (!ownerEmail.equals(username)) {
                throw new UnauthorizedException("Solo podés cancelar tus propios pedidos.");
            }
        }

        if (!isCustomer && !isAdminOrEmployee) {
            throw new UnauthorizedException("No tenés permiso para cancelar pedidos.");
        }

        CancellationReason reason = isAdminOrEmployee
                ? CancellationReason.ADMIN_CANCELLED
                : CancellationReason.USER_CANCELLED;

        Long actorUserId = resolveUserId(username);

        if (isAdminOrEmployee && note != null && !note.isBlank()) {
            orderLifecycleService.cancelPendingOrder(externalId, reason, actorUserId, note);
            return;
        }

        orderLifecycleService.cancelPendingOrder(externalId, reason, actorUserId);
    }

    private Long resolveUserId(String username) {
        if (username == null) {
            return null;
        }
        return userRepository.findByEmail(username)
                .map(UserEntity::getId)
                .orElse(null);
    }
    @Override
    public Page<OrderSummaryDTO> getOrdersByUserId(UUID userExternalId, OrderListingFilter filter, Pageable pageable) {

        UserEntity user = userRepository.findByExternalId(userExternalId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("User not found with ID: ", userExternalId));

        Page<OrderSummaryDTO> page = orderRepository.findAll(OrderListingSpecification.of(filter, userExternalId),
                        PageRequests.of(pageable, OrderListingSpecification.sort(filter.order())))
                .map(orderMapper::toSummary);
        withPaymentReview(page.getContent(), OrderSummaryDTO::getExternalId, OrderSummaryDTO::setPaymentReview);
        return page;
    }

}
