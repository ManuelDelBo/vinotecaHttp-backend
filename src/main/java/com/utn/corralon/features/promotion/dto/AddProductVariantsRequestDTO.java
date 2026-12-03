package com.utn.corralon.features.promotion.dto;

import java.math.BigDecimal;

/**
 * Accion manual "agregar todas las variantes actuales de un producto".
 *
 * @param fixedPrice precio promocional por unidad para todas ellas: obligatorio en FIXED_PRICE, y se omite en los
 *                   demas tipos. Las variantes que el producto cree despues NO se agregan solas.
 */
public record AddProductVariantsRequestDTO(BigDecimal fixedPrice) {
}
