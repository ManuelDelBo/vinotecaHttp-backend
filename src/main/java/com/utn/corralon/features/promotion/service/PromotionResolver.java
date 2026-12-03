package com.utn.corralon.features.promotion.service;

import com.utn.corralon.features.pricing.engine.PromotionRule;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.promotion.entity.PromotionEntity;
import com.utn.corralon.features.promotion.entity.PromotionVariantEntity;
import com.utn.corralon.features.promotion.repository.PromotionScopeRepository;
import com.utn.corralon.features.promotion.repository.PromotionVariantRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Resuelve QUE variantes alcanza cada promocion, uniendo las dos formas de alcance:
 * <ul>
 *   <li>variantes puntuales ({@code promotion_variants}; unico lugar con precio fijo), y</li>
 *   <li>alcances dinamicos ({@code promotion_scopes}: producto, categoria o marca completos), evaluados con los datos
 *       de hoy en cada consulta.</li>
 * </ul>
 * Una variante nunca se duplica dentro de la misma promocion. Es el unico punto que decide la pertenencia: el origen de
 * precios, las vistas publicas y la administracion lo usan, para que todos vean lo mismo.
 */
@Slf4j
@Component
public class PromotionResolver {

    /** Una promocion que alcanza a una variante, con el precio fijo si la variante es puntual. */
    public record Match(PromotionEntity promotion, ProductVariantEntity variant, BigDecimal fixedPrice) {
    }

    private final PromotionVariantRepository variantRepository;
    private final PromotionScopeRepository scopeRepository;

    public PromotionResolver(PromotionVariantRepository variantRepository, PromotionScopeRepository scopeRepository) {
        this.variantRepository = variantRepository;
        this.scopeRepository = scopeRepository;
    }

    /**
     * Promociones vigentes en {@code now} para cada variante del lote (clave: id de la variante). Dos consultas por
     * lote (puntuales y dinamicas), sin importar cuantas variantes o alcances haya.
     */
    public Map<Long, List<Match>> currentFor(Collection<ProductVariantEntity> variants, LocalDateTime now) {
        Map<Long, ProductVariantEntity> byId = variants.stream()
                .filter(Objects::nonNull)
                .filter(variant -> variant.getId() != null)
                .collect(Collectors.toMap(ProductVariantEntity::getId, Function.identity(), (a, b) -> a));

        if (byId.isEmpty()) {
            return Map.of();
        }

        // variante -> (promocion -> coincidencia). La puntual se registra primero: si ademas coincide por un alcance
        // dinamico, manda la puntual (es la que puede traer precio fijo) y no se duplica.
        Map<Long, Map<Long, Match>> result = new HashMap<>();

        for (PromotionVariantEntity row : variantRepository.findCurrentForVariants(byId.keySet(), now)) {
            result.computeIfAbsent(row.getVariant().getId(), key -> new LinkedHashMap<>())
                    .putIfAbsent(row.getPromotion().getId(), new Match(row.getPromotion(), row.getVariant(), row.getFixedPrice()));
        }

        for (Object[] pair : scopeRepository.findCurrentMatches(byId.keySet(), now)) {
            Long variantId = (Long) pair[0];
            PromotionEntity promotion = (PromotionEntity) pair[1];

            result.computeIfAbsent(variantId, key -> new LinkedHashMap<>())
                    .putIfAbsent(promotion.getId(), new Match(promotion, byId.get(variantId), null));
        }

        Map<Long, List<Match>> flat = new HashMap<>();
        result.forEach((variantId, matches) -> flat.put(variantId, new ArrayList<>(matches.values())));
        return flat;
    }

    /**
     * Variantes que hoy alcanza una promocion (puntuales y dinamicas), solo activas y de productos activos, sin
     * duplicados. No mira vigencia: es el alcance, no el calendario.
     */
    public List<Match> variantsOf(PromotionEntity promotion) {
        Map<Long, Match> result = new LinkedHashMap<>();

        for (var row : promotion.getVariants()) {
            ProductVariantEntity variant = row.getVariant();

            if (PromotionMapper.isParticipating(variant)) {
                result.putIfAbsent(variant.getId(), new Match(promotion, variant, row.getFixedPrice()));
            }
        }

        if (!promotion.getScopes().isEmpty()) {
            for (ProductVariantEntity variant : scopeRepository.findVariantsOf(promotion)) {
                result.putIfAbsent(variant.getId(), new Match(promotion, variant, null));
            }
        }

        return new ArrayList<>(result.values());
    }

    /**
     * Regla del motor para una coincidencia, o null si no debe aplicarse: datos mal formados, o un descuento por
     * unidad que deja la variante gratis o en negativo (un alcance dinamico no valida variante por variante cuando se
     * define la promocion, asi que se descarta al calcular).
     */
    public static PromotionRule ruleOf(Match match) {
        PromotionEntity promotion = match.promotion();

        try {
            return switch (promotion.getType()) {
                case PERCENT_OFF -> PromotionRule.percentOff(promotion.getId(), promotion.getName(),
                        promotion.getDiscountValue());
                case AMOUNT_OFF -> {
                    if (promotion.getDiscountValue().compareTo(match.variant().getPrice()) >= 0) {
                        log.warn("Promocion {} ignorada para la variante {}: el descuento por unidad no es menor que su precio.",
                                promotion.getId(), match.variant().getId());
                        yield null;
                    }
                    yield PromotionRule.amountOff(promotion.getId(), promotion.getName(), promotion.getDiscountValue());
                }
                case FIXED_PRICE -> PromotionRule.fixedPrice(promotion.getId(), promotion.getName(), match.fixedPrice());
                case BUY_X_PAY_Y -> PromotionRule.buyXPayY(promotion.getId(), promotion.getName(),
                        promotion.getBuyQty(), promotion.getPayQty());
            };
        } catch (RuntimeException ex) {
            log.warn("Promocion {} ignorada por datos invalidos: {}", promotion.getId(), ex.getMessage());
            return null;
        }
    }
}
