package com.utn.corralon.features.pricing.service;

import com.utn.corralon.features.pricing.engine.PromotionRule;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Origen de promociones de la Etapa 1: todavia no existen promociones en la base, asi que no hay ninguna. Los precios
 * son minorista o mayorista. La Etapa 3 lo reemplaza por la consulta real (un solo bean {@link PromotionSource}).
 */
@Component
public class NoPromotionSource implements PromotionSource {

    @Override
    public Map<UUID, List<PromotionRule>> promotionsFor(Collection<ProductVariantEntity> variants, LocalDateTime now) {
        return Map.of();
    }
}
