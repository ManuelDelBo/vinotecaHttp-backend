package com.utn.vinoteca.features.promotion.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.brand.entity.BrandEntity;
import com.utn.vinoteca.features.brand.repository.BrandRepository;
import com.utn.vinoteca.features.campaign.entity.CampaignEntity;
import com.utn.vinoteca.features.category.entity.CategoryEntity;
import com.utn.vinoteca.features.category.repository.CategoryRepository;
import com.utn.vinoteca.features.campaign.repository.CampaignRepository;
import com.utn.vinoteca.features.pricing.engine.PromotionType;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.product.repository.ProductRepository;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.productVariant.repository.ProductVariantRepository;
import com.utn.vinoteca.features.promotion.dto.AddProductVariantsRequestDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionRequestDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionResponseDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionScopeRequestDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionVariantRequestDTO;
import com.utn.vinoteca.features.promotion.entity.PromotionEntity;
import com.utn.vinoteca.features.promotion.entity.PromotionScopeEntity;
import com.utn.vinoteca.features.promotion.entity.PromotionScopeType;
import com.utn.vinoteca.features.promotion.entity.PromotionVariantEntity;
import com.utn.vinoteca.features.promotion.repository.PromotionRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Gestion administrativa de promociones. Todas las fechas se comparan con el reloj de Argentina.
 *
 * Reglas (las valida SIEMPRE el backend; la base refuerza las de un solo registro con CHECK):
 * <ul>
 *   <li>Cada tipo exige solo sus campos: PERCENT_OFF (0 &lt; % &le; 100), AMOUNT_OFF (importe por unidad &gt; 0, menor que
 *       el precio de cada variante), FIXED_PRICE (precio por variante, menor que su precio minorista), BUY_X_PAY_Y
 *       (2x1, 3x2: se paga al menos 1 y menos de las que se llevan).</li>
 *   <li>La vigencia de una promocion de campana queda dentro de la de la campana.</li>
 *   <li>Solo variantes activas de productos activos pueden agregarse; una promocion activa siempre tiene al menos una
 *       variante y, si es FIXED_PRICE, un precio en cada una.</li>
 * </ul>
 */
@Service
public class PromotionService implements IPromotionService {

    static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999.99");
    static final int MAX_BUY_QTY = 100;

    private final PromotionRepository promotionRepository;
    private final CampaignRepository campaignRepository;
    private final ProductVariantRepository variantRepository;
    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final BrandRepository brandRepository;
    private final PromotionMapper mapper;
    private final Clock clock;

    public PromotionService(PromotionRepository promotionRepository,
                            CampaignRepository campaignRepository,
                            ProductVariantRepository variantRepository,
                            ProductRepository productRepository,
                            CategoryRepository categoryRepository,
                            BrandRepository brandRepository,
                            PromotionMapper mapper,
                            @Qualifier(AppTime.ARGENTINA_CLOCK) Clock clock) {
        this.promotionRepository = promotionRepository;
        this.campaignRepository = campaignRepository;
        this.variantRepository = variantRepository;
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.brandRepository = brandRepository;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Override
    @Transactional
    public PromotionResponseDTO create(PromotionRequestDTO dto) {
        LocalDateTime now = LocalDateTime.now(clock);
        CampaignEntity campaign = findCampaign(dto.campaignId());

        PromotionEntity promotion = PromotionEntity.builder().active(false).build();
        applyDefinition(promotion, dto, campaign);
        validateWindow(dto.startAt(), dto.endAt(), now);
        validateInsideCampaign(promotion);

        if (dto.variants() != null) {
            for (PromotionVariantRequestDTO variant : dto.variants()) {
                putVariant(promotion, variant);
            }
        }

        if (dto.scopes() != null) {
            for (PromotionScopeRequestDTO scope : dto.scopes()) {
                putScope(promotion, scope.type(), scope.targetId());
            }
        }

        return mapper.toResponse(promotionRepository.save(promotion));
    }

    @Override
    @Transactional
    public PromotionResponseDTO update(UUID externalId, PromotionRequestDTO dto) {
        PromotionEntity promotion = find(externalId);
        LocalDateTime now = LocalDateTime.now(clock);

        boolean sameWindow = dto.startAt().equals(promotion.getStartAt()) && dto.endAt().equals(promotion.getEndAt());
        applyDefinition(promotion, dto, findCampaign(dto.campaignId()));

        if (!sameWindow) {
            validateWindow(dto.startAt(), dto.endAt(), now);
        }
        validateInsideCampaign(promotion);

        if (promotion.getType() == PromotionType.FIXED_PRICE && !promotion.getScopes().isEmpty()) {
            throw new BadRequestException(FIXED_PRICE_ONLY_VARIANTS);
        }

        // El cambio de tipo ajusta los precios fijos y revalida los importes contra las variantes que ya estan.
        for (PromotionVariantEntity row : promotion.getVariants()) {
            if (promotion.getType() != PromotionType.FIXED_PRICE) {
                row.setFixedPrice(null);
            }
            validateVariantPrice(promotion, row.getVariant(), row.getFixedPrice(), false);
        }

        // Una promocion vencida se puede corregir: no se publica por su fecha, y cambiar las fechas ya exige un fin futuro.
        if (promotion.isActive()) {
            assertComplete(promotion);
        }

        return mapper.toResponse(promotionRepository.save(promotion));
    }

    @Override
    @Transactional(readOnly = true)
    public PromotionResponseDTO getByExternalId(UUID externalId) {
        return mapper.toResponse(find(externalId));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<PromotionResponseDTO> list(Boolean active, UUID campaignExternalId, Boolean independent,
                                           Pageable pageable) {
        Long campaignId = campaignExternalId == null ? null : findCampaign(campaignExternalId).getId();

        return promotionRepository.search(active, campaignId, independent, pageable).map(mapper::toResponse);
    }

    @Override
    @Transactional
    public PromotionResponseDTO activate(UUID externalId) {
        PromotionEntity promotion = find(externalId);

        assertActivatable(promotion, LocalDateTime.now(clock));
        promotion.setActive(true);

        return mapper.toResponse(promotionRepository.save(promotion));
    }

    @Override
    @Transactional
    public PromotionResponseDTO deactivate(UUID externalId) {
        PromotionEntity promotion = find(externalId);
        promotion.setActive(false);

        return mapper.toResponse(promotionRepository.save(promotion));
    }

    @Override
    @Transactional
    public PromotionResponseDTO addVariants(UUID externalId, List<PromotionVariantRequestDTO> variants) {
        PromotionEntity promotion = find(externalId);

        for (PromotionVariantRequestDTO variant : variants) {
            putVariant(promotion, variant);
        }

        return mapper.toResponse(promotionRepository.save(promotion));
    }

    @Override
    @Transactional
    public PromotionResponseDTO removeVariant(UUID externalId, UUID variantExternalId) {
        PromotionEntity promotion = find(externalId);

        PromotionVariantEntity row = promotion.getVariants().stream()
                .filter(candidate -> candidate.getVariant().getExternalId().equals(variantExternalId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Variant not in promotion. ID: ", variantExternalId));

        if (promotion.isActive() && promotion.getVariants().size() == 1 && promotion.getScopes().isEmpty()) {
            throw new BusinessRuleException(
                    "Una promoción activa necesita al menos un alcance: desactivala antes de quitar el último.");
        }

        promotion.getVariants().remove(row);

        return mapper.toResponse(promotionRepository.save(promotion));
    }

    @Override
    @Transactional
    public PromotionResponseDTO addScopes(UUID externalId, List<PromotionScopeRequestDTO> scopes) {
        PromotionEntity promotion = find(externalId);

        for (PromotionScopeRequestDTO scope : scopes) {
            putScope(promotion, scope.type(), scope.targetId());
        }

        return mapper.toResponse(promotionRepository.save(promotion));
    }

    @Override
    @Transactional
    public PromotionResponseDTO removeScope(UUID externalId, PromotionScopeType type, UUID targetExternalId) {
        PromotionEntity promotion = find(externalId);

        PromotionScopeEntity scope = promotion.getScopes().stream()
                .filter(candidate -> candidate.getScopeType() == type
                        && targetExternalIdOf(candidate).equals(targetExternalId))
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Scope not in promotion. ID: ", targetExternalId));

        if (promotion.isActive() && promotion.getScopes().size() == 1 && promotion.getVariants().isEmpty()) {
            throw new BusinessRuleException(
                    "Una promoción activa necesita al menos un alcance: desactivala antes de quitar el último.");
        }

        promotion.getScopes().remove(scope);

        return mapper.toResponse(promotionRepository.save(promotion));
    }

    @Override
    @Transactional(readOnly = true)
    public List<PromotionResponseDTO.Scope> getScopes(UUID externalId) {
        return mapper.toResponse(find(externalId)).scopes();
    }

    @Override
    @Transactional
    public PromotionResponseDTO addAllVariantsOfProduct(UUID externalId, UUID productExternalId,
                                                        AddProductVariantsRequestDTO dto) {
        PromotionEntity promotion = find(externalId);
        ProductEntity product = productRepository.findByExternalId(productExternalId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found. ID: ", productExternalId));

        if (!product.isActive()) {
            throw new BadRequestException("El producto no está activo.");
        }

        List<ProductVariantEntity> current = variantRepository.findByProductIdAndActiveTrueOrderByIdAsc(product.getId());

        if (current.isEmpty()) {
            throw new BadRequestException("El producto no tiene variantes activas para agregar.");
        }

        BigDecimal fixedPrice = dto == null ? null : dto.fixedPrice();

        for (ProductVariantEntity variant : current) {
            putVariant(promotion, variant, fixedPrice);
        }

        return mapper.toResponse(promotionRepository.save(promotion));
    }

    // ------------------------------------------------------------------ reglas

    /** Aplica y valida los campos propios de la promocion (nombre, tipo, valores y fechas). */
    private void applyDefinition(PromotionEntity promotion, PromotionRequestDTO dto, CampaignEntity campaign) {
        String name = dto.name() == null ? "" : dto.name().trim();
        if (name.isEmpty() || name.length() > 255) {
            throw new BadRequestException("El nombre es obligatorio y admite hasta 255 caracteres.");
        }

        validateTypeFields(dto.type(), dto.discountValue(), dto.buyQty(), dto.payQty());

        if (dto.startAt() == null || dto.endAt() == null || !dto.startAt().isBefore(dto.endAt())) {
            throw new BadRequestException("La fecha de fin debe ser posterior a la de inicio.");
        }

        promotion.setName(name);
        promotion.setType(dto.type());
        promotion.setDiscountValue(dto.discountValue() == null ? null : dto.discountValue().stripTrailingZeros().setScale(2));
        promotion.setBuyQty(dto.type() == PromotionType.BUY_X_PAY_Y ? dto.buyQty() : null);
        promotion.setPayQty(dto.type() == PromotionType.BUY_X_PAY_Y ? dto.payQty() : null);
        promotion.setStartAt(dto.startAt());
        promotion.setEndAt(dto.endAt());
        promotion.setCampaign(campaign);
    }

    static void validateTypeFields(PromotionType type, BigDecimal value, Integer buyQty, Integer payQty) {
        if (type == null) {
            throw new BadRequestException("El tipo de promoción es obligatorio.");
        }

        boolean usesValue = type == PromotionType.PERCENT_OFF || type == PromotionType.AMOUNT_OFF;
        boolean usesQuantities = type == PromotionType.BUY_X_PAY_Y;

        if (!usesValue && value != null) {
            throw new BadRequestException("El tipo " + type + " no usa un valor de descuento.");
        }
        if (!usesQuantities && (buyQty != null || payQty != null)) {
            throw new BadRequestException("Las cantidades solo corresponden a las promociones X por Y.");
        }

        switch (type) {
            case PERCENT_OFF -> {
                requireMoney(value, "El porcentaje");
                if (value.compareTo(BigDecimal.valueOf(100)) > 0) {
                    throw new BadRequestException("El porcentaje no puede superar 100.");
                }
            }
            case AMOUNT_OFF -> requireMoney(value, "El importe a descontar por unidad");
            case FIXED_PRICE -> {
                // El precio va por variante.
            }
            case BUY_X_PAY_Y -> {
                if (buyQty == null || payQty == null) {
                    throw new BadRequestException("Indicá cuántas unidades se llevan y cuántas se pagan.");
                }
                if (buyQty < 2 || buyQty > MAX_BUY_QTY) {
                    throw new BadRequestException("Las unidades que se llevan van de 2 a " + MAX_BUY_QTY + ".");
                }
                if (payQty < 1 || payQty >= buyQty) {
                    throw new BadRequestException("Se paga al menos 1 unidad y menos de las que se llevan (2x1, 3x2).");
                }
            }
        }
    }

    private static void requireMoney(BigDecimal value, String label) {
        if (value == null || value.signum() <= 0) {
            throw new BadRequestException(label + " debe ser mayor que 0.");
        }
        if (value.stripTrailingZeros().scale() > 2) {
            throw new BadRequestException(label + " admite hasta 2 decimales.");
        }
        if (value.compareTo(MAX_AMOUNT) > 0) {
            throw new BadRequestException(label + " es demasiado grande.");
        }
    }

    private static void validateWindow(LocalDateTime startAt, LocalDateTime endAt, LocalDateTime now) {
        if (!endAt.isAfter(now)) {
            throw new BadRequestException("La vigencia ya terminó: la fecha de fin debe ser futura.");
        }
    }

    /** La vigencia de una promocion de campana no puede exceder la de la campana. */
    private static void validateInsideCampaign(PromotionEntity promotion) {
        CampaignEntity campaign = promotion.getCampaign();

        if (campaign != null
                && (promotion.getStartAt().isBefore(campaign.getStartAt())
                || promotion.getEndAt().isAfter(campaign.getEndAt()))) {
            throw new BusinessRuleException("La vigencia de la promoción debe estar dentro de la de la campaña ("
                    + campaign.getStartAt() + " a " + campaign.getEndAt() + ").");
        }
    }

    private void assertActivatable(PromotionEntity promotion, LocalDateTime now) {
        if (!promotion.getEndAt().isAfter(now)) {
            throw new BusinessRuleException("La promoción ya venció: cambiá sus fechas antes de activarla.");
        }
        assertComplete(promotion);
    }

    /** Lo que una promocion activa necesita siempre, este vigente o no. */
    private static void assertComplete(PromotionEntity promotion) {
        if (promotion.getVariants().isEmpty() && promotion.getScopes().isEmpty()) {
            throw new BusinessRuleException(
                    "Agregá al menos una variante, producto, categoría o marca antes de activar la promoción.");
        }
        if (promotion.getType() == PromotionType.FIXED_PRICE
                && promotion.getVariants().stream().anyMatch(row -> row.getFixedPrice() == null)) {
            throw new BusinessRuleException("Todas las variantes de una promoción de precio fijo necesitan su precio.");
        }
    }

    // ------------------------------------------------------------------ variantes

    private void putVariant(PromotionEntity promotion, PromotionVariantRequestDTO request) {
        ProductVariantEntity variant = variantRepository.findByExternalId(request.variantId())
                .orElseThrow(() -> new ResourceNotFoundException("Variant not found. ID: ", request.variantId()));

        putVariant(promotion, variant, request.fixedPrice());
    }

    private void putVariant(PromotionEntity promotion, ProductVariantEntity variant, BigDecimal fixedPrice) {
        if (!Boolean.TRUE.equals(variant.getActive()) || !variant.getProduct().isActive()) {
            throw new BadRequestException("La variante «" + variant.getProduct().getName() + " - "
                    + variant.getAttribute() + "» no está activa: solo participan variantes y productos activos.");
        }

        boolean fixed = promotion.getType() == PromotionType.FIXED_PRICE;
        validateVariantPrice(promotion, variant, fixedPrice, fixed);

        BigDecimal price = fixed ? fixedPrice.stripTrailingZeros().setScale(2) : null;

        promotion.getVariants().stream()
                .filter(row -> row.getVariant().getId().equals(variant.getId()))
                .findFirst()
                .ifPresentOrElse(
                        row -> row.setFixedPrice(price),
                        () -> promotion.getVariants().add(PromotionVariantEntity.builder()
                                .promotion(promotion)
                                .variant(variant)
                                .fixedPrice(price)
                                .build()));
    }

    /**
     * El descuento debe ser real: el precio fijo es menor que el minorista y el importe por unidad es menor que el
     * precio. {@code priceRequired} exige el precio fijo (FIXED_PRICE).
     */
    private static void validateVariantPrice(PromotionEntity promotion, ProductVariantEntity variant,
                                             BigDecimal fixedPrice, boolean priceRequired) {
        String label = variant.getProduct().getName() + " - " + variant.getAttribute();

        if (promotion.getType() != PromotionType.FIXED_PRICE) {
            if (fixedPrice != null) {
                throw new BadRequestException("Solo las promociones de precio fijo llevan un precio por variante.");
            }
        } else if (fixedPrice == null) {
            if (priceRequired) {
                throw new BadRequestException("Falta el precio promocional de «" + label + "».");
            }
        } else {
            requireMoney(fixedPrice, "El precio promocional");
            if (fixedPrice.compareTo(variant.getPrice()) >= 0) {
                throw new BadRequestException("El precio promocional de «" + label
                        + "» debe ser menor que su precio minorista (" + variant.getPrice().toPlainString() + ").");
            }
        }

        if (promotion.getType() == PromotionType.AMOUNT_OFF
                && promotion.getDiscountValue() != null
                && promotion.getDiscountValue().compareTo(variant.getPrice()) >= 0) {
            throw new BadRequestException("El descuento por unidad debe ser menor que el precio de «" + label
                    + "» (" + variant.getPrice().toPlainString() + ").");
        }
    }

    // ------------------------------------------------------------------ alcances dinamicos

    private static final String FIXED_PRICE_ONLY_VARIANTS =
            "Una promoción de precio fijo solo admite variantes puntuales: el precio se define por variante.";

    /** Asocia un producto, categoria o marca completos (si ya estaba asociado no hace nada). */
    private void putScope(PromotionEntity promotion, PromotionScopeType type, UUID targetExternalId) {
        if (promotion.getType() == PromotionType.FIXED_PRICE) {
            throw new BadRequestException(FIXED_PRICE_ONLY_VARIANTS);
        }

        PromotionScopeEntity.PromotionScopeEntityBuilder scope = PromotionScopeEntity.builder()
                .promotion(promotion).scopeType(type);
        Long targetId;

        switch (type) {
            case PRODUCT -> {
                ProductEntity product = productRepository.findByExternalId(targetExternalId)
                        .orElseThrow(() -> new ResourceNotFoundException("Product not found. ID: ", targetExternalId));
                if (!product.isActive()) {
                    throw new BadRequestException("El producto «" + product.getName() + "» no está activo.");
                }
                scope.product(product);
                targetId = product.getId();
            }
            case CATEGORY -> {
                CategoryEntity category = categoryRepository.findByExternalId(targetExternalId)
                        .orElseThrow(() -> new ResourceNotFoundException("Category not found. ID: ", targetExternalId));
                if (!Boolean.TRUE.equals(category.getActive())) {
                    throw new BadRequestException("La categoría «" + category.getName() + "» no está activa.");
                }
                scope.category(category);
                targetId = category.getId();
            }
            case BRAND -> {
                BrandEntity brand = brandRepository.findByExternalId(targetExternalId)
                        .orElseThrow(() -> new ResourceNotFoundException("Brand not found. ID: ", targetExternalId));
                if (!Boolean.TRUE.equals(brand.getActive())) {
                    throw new BadRequestException("La marca «" + brand.getName() + "» no está activa.");
                }
                scope.brand(brand);
                targetId = brand.getId();
            }
            default -> throw new BadRequestException("Tipo de alcance desconocido.");
        }

        if (promotion.getScopes().stream().noneMatch(existing -> existing.matches(type, targetId))) {
            promotion.getScopes().add(scope.build());
        }
    }

    private static UUID targetExternalIdOf(PromotionScopeEntity scope) {
        return switch (scope.getScopeType()) {
            case PRODUCT -> scope.getProduct().getExternalId();
            case CATEGORY -> scope.getCategory().getExternalId();
            case BRAND -> scope.getBrand().getExternalId();
        };
    }

    // ------------------------------------------------------------------ busqueda

    private PromotionEntity find(UUID externalId) {
        return promotionRepository.findByExternalId(externalId)
                .orElseThrow(() -> new ResourceNotFoundException("Promotion not found. ID: ", externalId));
    }

    private CampaignEntity findCampaign(UUID campaignExternalId) {
        if (campaignExternalId == null) {
            return null;
        }

        return campaignRepository.findByExternalId(campaignExternalId)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign not found. ID: ", campaignExternalId));
    }
}
