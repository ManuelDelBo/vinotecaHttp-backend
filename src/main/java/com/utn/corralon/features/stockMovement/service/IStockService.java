package com.utn.corralon.features.stockMovement.service;

import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;

import java.util.Collection;
import java.util.UUID;

/**
 * Punto unico de modificacion de stock. Toda operacion actualiza la variante,
 * calcula el stock resultante y registra su movimiento en la misma transaccion.
 */
public interface IStockService {

    ProductVariantEntity registerEntry(UUID variantExternalId,
                                       Integer quantity,
                                       String reason,
                                       Long createdByUserId);

    ProductVariantEntity registerSale(UUID variantExternalId,
                                      Integer quantity,
                                      Long orderId,
                                      Long orderItemId,
                                      Long createdByUserId,
                                      String reason);

    ProductVariantEntity restoreStock(UUID variantExternalId,
                                      Integer quantity,
                                      Long orderId,
                                      Long orderItemId,
                                      Long createdByUserId,
                                      String reason);

    ProductVariantEntity registerAdjustment(UUID variantExternalId,
                                            Integer quantityDelta,
                                            String reason,
                                            Long createdByUserId);

    /**
     * Ajuste que solo se aplica si el stock actual coincide con el que el
     * usuario estaba viendo. Si otro movimiento lo cambio mientras tanto, se
     * rechaza para que se confirme de nuevo con el valor actual.
     *
     * @param expectedStock stock esperado, o null para no comprobarlo
     */
    ProductVariantEntity registerAdjustment(UUID variantExternalId,
                                            Integer quantityDelta,
                                            String reason,
                                            Long createdByUserId,
                                            Integer expectedStock);

    /**
     * Bloquea las variantes indicadas en orden deterministico (para evitar
     * deadlocks entre operaciones concurrentes) y deja su estado en memoria
     * igual al confirmado en la base. Debe llamarse dentro de una transaccion,
     * antes de leer stock, precio o estado de esas variantes.
     */
    void lockVariantsForUpdate(Collection<UUID> variantExternalIds);
}
