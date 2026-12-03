package com.utn.corralon.features.pricing.service;

import com.utn.corralon.features.pricing.engine.PromotionRule;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * De donde salen las promociones vigentes. Una sola consulta para TODAS las variantes que se estan cotizando (un
 * carrito o una pagina del catalogo), no una por variante.
 *
 * Contrato: solo devuelve promociones vigentes en {@code now} (hora de Argentina) que aplican a cada variante. Las
 * vencidas o todavia no iniciadas no afectan los precios. Las variantes sin promociones pueden faltar en el mapa.
 */
public interface PromotionSource {

    Map<UUID, List<PromotionRule>> promotionsFor(Collection<ProductVariantEntity> variants, LocalDateTime now);
}
