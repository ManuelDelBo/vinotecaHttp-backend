package com.utn.corralon.features.cart.service;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.CartTransferUnavailableException;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.features.cart.dto.CartMergeRequestDTO;
import com.utn.corralon.features.cart.dto.CartMergeResultDTO;
import com.utn.corralon.features.cart.dto.CartResponseDTO;
import com.utn.corralon.features.cart.dto.CartTransferProblemDTO;
import com.utn.corralon.features.cart.dto.CartTransferStrategy;
import com.utn.corralon.features.cart.dto.GuestCartPreviewRequestDTO;
import com.utn.corralon.features.cart.dto.GuestCartPreviewResponseDTO;
import com.utn.corralon.features.cart.dto.UnavailablePolicy;
import com.utn.corralon.features.cart.entity.CartEntity;
import com.utn.corralon.features.cart.entity.CartTransferEntity;
import com.utn.corralon.features.cart.repository.CartRepository;
import com.utn.corralon.features.cart.repository.CartTransferRepository;
import com.utn.corralon.features.cart_item.dto.CartItemAvailability;
import com.utn.corralon.features.cart_item.dto.CartItemRequestDTO;
import com.utn.corralon.features.cart_item.dto.CartItemResponseDTO;
import com.utn.corralon.features.cart_item.entity.CartItemEntity;
import com.utn.corralon.features.order.util.CheckoutCanonicalPayload;
import com.utn.corralon.features.pricing.engine.PriceQuote;
import com.utn.corralon.features.pricing.service.PricingService;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.productVariant.repository.ProductVariantRepository;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Carrito de invitado: vista previa publica (solo consulta) y transferencia idempotente
 * al carrito de la cuenta al iniciar sesion.
 */
@Service
public class GuestCartService {

    /** Maximo de lineas distintas por solicitud. */
    public static final int MAX_LINES = 50;
    /** Maximo de unidades por linea (tambien para la suma cuenta + invitado). */
    public static final int MAX_LINE_QUANTITY = 999;

    static final String REASON_NOT_FOUND = "NOT_FOUND";
    static final String REASON_QUANTITY_LIMIT = "QUANTITY_LIMIT";

    private final CartRepository cartRepository;
    private final CartTransferRepository transferRepository;
    private final UserRepository userRepository;
    private final ProductVariantRepository productVariantRepository;
    private final PricingService pricingService;
    private final ICartService cartService;
    private final TransactionTemplate transaction;

    public GuestCartService(CartRepository cartRepository,
                            CartTransferRepository transferRepository,
                            UserRepository userRepository,
                            ProductVariantRepository productVariantRepository,
                            PricingService pricingService,
                            ICartService cartService,
                            PlatformTransactionManager transactionManager) {
        this.cartRepository = cartRepository;
        this.transferRepository = transferRepository;
        this.userRepository = userRepository;
        this.productVariantRepository = productVariantRepository;
        this.pricingService = pricingService;
        this.cartService = cartService;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // -------------------------------------------------------------------------
    // Vista previa: exclusivamente de consulta. No toca ninguna tabla.
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public GuestCartPreviewResponseDTO preview(GuestCartPreviewRequestDTO request) {
        List<CartItemRequestDTO> items = validatedItems(request == null ? null : request.getItems(), true);

        List<UUID> unknown = new ArrayList<>();
        List<CartItemRequestDTO> known = new ArrayList<>();
        List<ProductVariantEntity> variants = new ArrayList<>();

        for (CartItemRequestDTO item : items) {
            Optional<ProductVariantEntity> found =
                    productVariantRepository.findByExternalId(item.getProductVariantId());

            if (found.isEmpty()) {
                unknown.add(item.getProductVariantId());
                continue;
            }

            known.add(item);
            variants.add(found.get());
        }

        // Misma cotizacion por lote que el carrito de la cuenta y el checkout (promociones leidas una sola vez).
        List<PriceQuote> quotes = pricingService.quoteAll(java.util.stream.IntStream.range(0, known.size())
                .mapToObj(index -> new PricingService.QuoteRequest(variants.get(index), known.get(index).getQuantity()))
                .toList());

        List<CartItemResponseDTO> lines = new ArrayList<>();

        for (int index = 0; index < known.size(); index++) {
            ProductVariantEntity variant = variants.get(index);
            int quantity = known.get(index).getQuantity();
            CartItemAvailability availability = CartAvailabilityRules.availabilityOf(variant, quantity);

            CartItemResponseDTO line = CartItemResponseDTO.builder()
                    .productVariantExternalId(variant.getExternalId())
                    .productName(variant.getProduct() != null ? variant.getProduct().getName() : null)
                    .variantAttribute(variant.getAttribute())
                    .quantity(quantity)
                    .availability(availability)
                    .available(availability == CartItemAvailability.AVAILABLE)
                    .availableStock(CartAvailabilityRules.purchasableStock(variant))
                    .build();

            CartPricing.applyQuote(line, quotes.get(index));
            lines.add(line);
        }

        CartResponseDTO cart = CartResponseDTO.builder()
                .cartItems(lines)
                .purchasable(!lines.isEmpty() && unknown.isEmpty()
                        && lines.stream().allMatch(line -> Boolean.TRUE.equals(line.getAvailable())))
                .build();

        CartPricing.applyTotals(cart, lines);

        return GuestCartPreviewResponseDTO.builder().cart(cart).unknownVariantIds(unknown).build();
    }

    // -------------------------------------------------------------------------
    // Transferencia del carrito de invitado a la cuenta
    // -------------------------------------------------------------------------

    public CartMergeResultDTO merge(String username, CartMergeRequestDTO request) {
        List<CartItemRequestDTO> items = validatedItems(request.getItems(), false);
        String transferId = validatedTransferId(request.getTransferId());
        UnavailablePolicy policy = request.getOnUnavailable() != null
                ? request.getOnUnavailable() : UnavailablePolicy.FAIL;
        String hash = requestHash(request.getStrategy(), policy, items);

        UserEntity user = getActiveUser(username);

        Outcome outcome;
        try {
            outcome = transaction.execute(status ->
                    apply(user.getId(), transferId, request.getStrategy(), policy, items, hash));
        } catch (DataIntegrityViolationException ex) {
            // Ultima defensa: la clave unica (user_id, transfer_id) detecto que otra transaccion aplico
            // este mismo transferId entre nuestra consulta y el alta. No se aplico nada aca: se responde
            // como repeticion.
            outcome = transaction.execute(status ->
                    existingOutcome(user.getId(), transferId, hash).orElseThrow(() -> ex));
        }

        // Con la transferencia ya confirmada (o ya aplicada antes): se devuelve el carrito actual.
        CartResponseDTO cart = cartService.getCart(username);

        return CartMergeResultDTO.builder()
                .cart(cart)
                .transferredLines(outcome.transferred())
                .skippedLines(outcome.skippedLines())
                .skipped(outcome.skipped())
                .replayed(outcome.replayed())
                .build();
    }

    private Outcome apply(Long userId, String transferId, CartTransferStrategy strategy,
                          UnavailablePolicy policy, List<CartItemRequestDTO> items, String hash) {

        // Bloqueo de la fila del usuario: serializa transferencias simultaneas de la misma cuenta,
        // incluso cuando el carrito todavia no existe.
        UserEntity user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: ", userId));

        Optional<Outcome> already = existingOutcome(userId, transferId, hash);
        if (already.isPresent()) {
            return already.get();
        }

        CartEntity cart = cartRepository.findByUserForUpdate(user)
                .orElseGet(() -> CartEntity.builder().user(user).cartItems(new ArrayList<>()).build());

        Map<UUID, CartItemEntity> current = new HashMap<>();
        for (CartItemEntity existing : cart.getCartItems()) {
            current.put(existing.getProductVariant().getExternalId(), existing);
        }

        List<Planned> planned = new ArrayList<>();
        List<CartTransferProblemDTO> problems = new ArrayList<>();

        for (CartItemRequestDTO item : items) {
            UUID variantId = item.getProductVariantId();
            int guestQuantity = item.getQuantity();
            int existingQuantity = strategy == CartTransferStrategy.COMBINE && current.containsKey(variantId)
                    ? current.get(variantId).getQuantity() : 0;
            int total = existingQuantity + guestQuantity;

            Optional<ProductVariantEntity> found = productVariantRepository.findByExternalId(variantId);

            if (found.isEmpty()) {
                problems.add(problem(variantId, "Producto no disponible", REASON_NOT_FOUND, total, 0,
                        "Este producto ya no existe en el catálogo."));
                continue;
            }

            ProductVariantEntity variant = found.get();
            CartItemAvailability availability = CartAvailabilityRules.availabilityOf(variant, total);

            if (availability != CartItemAvailability.AVAILABLE) {
                problems.add(problem(variantId, CartAvailabilityRules.describe(variant), availability.name(),
                        total, CartAvailabilityRules.purchasableStock(variant),
                        problemMessage(availability, total, variant, existingQuantity)));
                continue;
            }

            if (total > MAX_LINE_QUANTITY) {
                problems.add(problem(variantId, CartAvailabilityRules.describe(variant), REASON_QUANTITY_LIMIT,
                        total, MAX_LINE_QUANTITY,
                        "La cantidad máxima por producto es " + MAX_LINE_QUANTITY + "."));
                continue;
            }

            planned.add(new Planned(variant, total));
        }

        // Atomico: con FAIL (o si no queda nada para transferir) no se cambia nada y no se registra
        // la transferencia; el cliente puede ajustar y volver a intentar con otro transferId.
        if (!problems.isEmpty() && (policy == UnavailablePolicy.FAIL || planned.isEmpty())) {
            throw new CartTransferUnavailableException(
                    "No se pudieron transferir todos los productos. No se modificó el carrito de tu cuenta.",
                    problems);
        }

        Set<UUID> keep = planned.stream()
                .map(p -> p.variant().getExternalId())
                .collect(Collectors.toSet());

        if (strategy == CartTransferStrategy.REPLACE) {
            for (CartItemEntity existing : new ArrayList<>(cart.getCartItems())) {
                if (!keep.contains(existing.getProductVariant().getExternalId())) {
                    cart.removeCartItem(existing);
                }
            }
        }

        for (Planned plan : planned) {
            CartItemEntity existing = current.get(plan.variant().getExternalId());
            if (existing != null && cart.getCartItems().contains(existing)) {
                existing.setQuantity(plan.quantity());
            } else {
                cart.addCartItem(CartItemEntity.builder()
                        .productVariant(plan.variant())
                        .quantity(plan.quantity())
                        .build());
            }
        }

        cartRepository.save(cart);

        // El registro de la transferencia va en la MISMA transaccion que el cambio del carrito.
        transferRepository.saveAndFlush(CartTransferEntity.builder()
                .user(user)
                .transferId(transferId)
                .strategy(strategy)
                .requestHash(hash)
                .transferredLines(planned.size())
                .skippedLines(problems.size())
                .build());

        return new Outcome(false, planned.size(), problems.size(), problems);
    }

    private Optional<Outcome> existingOutcome(Long userId, String transferId, String hash) {
        return transferRepository.findByUserIdAndTransferId(userId, transferId).map(existing -> {
            if (!existing.getRequestHash().equals(hash)) {
                throw new BusinessRuleException(
                        "El identificador de transferencia ya se usó con un contenido diferente.");
            }
            return new Outcome(true, existing.getTransferredLines(), existing.getSkippedLines(), List.of());
        });
    }

    private static String problemMessage(CartItemAvailability availability, int total,
                                         ProductVariantEntity variant, int alreadyInAccount) {
        return switch (availability) {
            case VARIANT_INACTIVE, PRODUCT_INACTIVE -> "Ya no está disponible para la venta.";
            case OUT_OF_STOCK -> "No tiene stock disponible.";
            case INSUFFICIENT_STOCK -> alreadyInAccount > 0
                    ? "Entre tu cuenta (" + alreadyInAccount + ") y el carrito de invitado sumarían " + total
                            + " y quedan " + variant.getStock() + "."
                    : "Pediste " + total + " y quedan " + variant.getStock() + ".";
            case AVAILABLE -> null;
        };
    }

    private static CartTransferProblemDTO problem(UUID variantId, String name, String reason,
                                                  int requested, int availableStock, String message) {
        return CartTransferProblemDTO.builder()
                .productVariantId(variantId)
                .name(name)
                .reason(reason)
                .requestedQuantity(requested)
                .availableStock(availableStock)
                .message(message)
                .build();
    }

    // -------------------------------------------------------------------------
    // Validaciones y utilidades
    // -------------------------------------------------------------------------

    /** Limites y formato validados en el backend, sin confiar en el cliente. */
    private List<CartItemRequestDTO> validatedItems(List<CartItemRequestDTO> items, boolean allowEmpty) {
        if (items == null) {
            throw new BadRequestException("Items cannot be null");
        }

        if (items.isEmpty() && !allowEmpty) {
            throw new BadRequestException("El carrito de invitado no tiene productos para transferir.");
        }

        if (items.size() > MAX_LINES) {
            throw new BadRequestException("El carrito no puede tener más de " + MAX_LINES + " productos distintos.");
        }

        Set<UUID> seen = new HashSet<>();

        for (CartItemRequestDTO item : items) {
            if (item == null || item.getProductVariantId() == null) {
                throw new BadRequestException("Product variant ID cannot be null.");
            }

            if (item.getQuantity() == null || item.getQuantity() < 1) {
                throw new BadRequestException("La cantidad mínima es 1.");
            }

            if (item.getQuantity() > MAX_LINE_QUANTITY) {
                throw new BadRequestException("La cantidad máxima por producto es " + MAX_LINE_QUANTITY + ".");
            }

            if (!seen.add(item.getProductVariantId())) {
                throw new BadRequestException(
                        "Duplicate product variant ID in cart: " + item.getProductVariantId());
            }
        }

        return items;
    }

    private static String validatedTransferId(String transferId) {
        try {
            return UUID.fromString(transferId.trim()).toString();
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new BadRequestException("transferId must be a valid UUID.");
        }
    }

    /** SHA-256 del contenido pedido; no depende del orden de las lineas. */
    static String requestHash(CartTransferStrategy strategy, UnavailablePolicy policy,
                              List<CartItemRequestDTO> items) {
        Map<String, Integer> sorted = new LinkedHashMap<>();
        items.stream()
                .sorted((a, b) -> a.getProductVariantId().compareTo(b.getProductVariantId()))
                .forEach(item -> sorted.put(item.getProductVariantId().toString(), item.getQuantity()));

        String canonical = strategy.name() + "|" + policy.name() + "|" + sorted.entrySet().stream()
                .map(entry -> entry.getKey() + ":" + entry.getValue())
                .collect(Collectors.joining(","));

        return CheckoutCanonicalPayload.sha256Hex(canonical);
    }

    private UserEntity getActiveUser(String username) {
        UserEntity user = userRepository.findByEmail(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: ", username));

        if (!Boolean.TRUE.equals(user.getActive())) {
            throw new BusinessRuleException("User is inactive");
        }

        return user;
    }

    private record Planned(ProductVariantEntity variant, int quantity) {
    }

    private record Outcome(boolean replayed, int transferred, int skippedLines,
                           List<CartTransferProblemDTO> skipped) {
    }
}
