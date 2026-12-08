package com.utn.corralon.features.productVariant.service;

import org.springframework.data.domain.Pageable;
import com.utn.corralon.features.productVariant.dto.StockPageDTO;
import com.utn.corralon.features.productVariant.dto.ProductVariantRequestDTO;
import com.utn.corralon.features.productVariant.dto.ProductVariantResponseDTO;
import com.utn.corralon.features.stockMovement.dto.StockMovementRequestDTO;
import com.utn.corralon.features.stockMovement.dto.StockReceiptRequestDTO;
import com.utn.corralon.features.stockMovement.dto.StockReceiptResultDTO;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface IProductVariantService {

    ProductVariantResponseDTO getById(UUID externalId);
    ProductVariantResponseDTO create(ProductVariantRequestDTO productVariantRequestDTO);
    ProductVariantResponseDTO create(ProductVariantRequestDTO productVariantRequestDTO, String username);
    ProductVariantResponseDTO update(UUID externalId,
                                     ProductVariantRequestDTO productVariantRequestDTO);
    void delete(UUID externalId);
    void activate(UUID externalId);
    StockReceiptResultDTO registerReceipt(StockReceiptRequestDTO dto, String username);
    ProductVariantResponseDTO adjustStock(StockMovementRequestDTO dto, String username);
    Integer getAvailableStock(UUID variantId);


    List<ProductVariantResponseDTO> search(String attribute,
                                           BigDecimal minPrice,
                                           BigDecimal maxPrice,
                                           Integer minStock,
                                           UUID productId,
                                           UUID categoryId,
                                           UUID brandId,
                                           String productName);
    List<ProductVariantResponseDTO> getInactive(
            String attribute,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            Integer minStock,
            UUID productId,
            UUID categoryId,
            UUID brandId,
            String productName
    );

    /** Variantes activas de la pantalla de stock, filtradas, ordenadas y paginadas. */
    StockPageDTO getStock(String search, String idPart, UUID categoryId, UUID brandId, UUID supplierId, String sort,
                          Pageable pageable);
}
