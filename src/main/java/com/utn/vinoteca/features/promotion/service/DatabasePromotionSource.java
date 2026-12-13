package com.utn.vinoteca.features.promotion.service;

import com.utn.vinoteca.features.pricing.engine.PromotionRule;
import com.utn.vinoteca.features.pricing.service.PromotionSource;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Origen real de promociones. Solo entrega promociones activas y vigentes en {@code now} (hora de Argentina) cuya
 * campana (si tiene) tambien esta activa y vigente, y solo para variantes y productos activos. El alcance (variantes
 * puntuales y producto/categoria/marca completos) lo resuelve {@link PromotionResolver} con consultas por lote, no por
 * variante.
 */
@Component
@RequiredArgsConstructor
public class DatabasePromotionSource implements PromotionSource {

    private final PromotionResolver resolver;

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, List<PromotionRule>> promotionsFor(Collection<ProductVariantEntity> variants, LocalDateTime now) {
        Map<UUID, List<PromotionRule>> byVariant = new HashMap<>();

        resolver.currentFor(variants, now).values().forEach(matches -> {
            for (PromotionResolver.Match match : matches) {
                PromotionRule rule = PromotionResolver.ruleOf(match);

                if (rule != null) {
                    byVariant.computeIfAbsent(match.variant().getExternalId(), key -> new ArrayList<>()).add(rule);
                }
            }
        });

        return byVariant;
    }
}
