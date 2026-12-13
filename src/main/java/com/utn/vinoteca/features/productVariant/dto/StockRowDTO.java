package com.utn.vinoteca.features.productVariant.dto;

import java.util.UUID;

/** Una variante en la pantalla de stock, con los datos de su producto que se muestran y filtran. */
public record StockRowDTO(ProductVariantResponseDTO variant, UUID categoryId, String categoryName, UUID brandId,
                          String brandName, UUID supplierId, String supplierName) {
}
