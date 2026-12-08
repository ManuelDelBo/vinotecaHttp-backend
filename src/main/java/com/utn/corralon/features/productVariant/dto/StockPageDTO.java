package com.utn.corralon.features.productVariant.dto;

import org.springframework.data.web.PagedModel;

import java.util.List;

/**
 * Pagina del stock, con el mismo formato que los demas listados (content y page) y dos totales que no dependen de los
 * filtros: las variantes activas y cuantas de ellas tienen stock bajo (unidades menores o iguales a lowStockThreshold).
 */
public record StockPageDTO(List<StockRowDTO> content, PagedModel.PageMetadata page, long totalVariants,
                           long lowStockCount, int lowStockThreshold) {
}
