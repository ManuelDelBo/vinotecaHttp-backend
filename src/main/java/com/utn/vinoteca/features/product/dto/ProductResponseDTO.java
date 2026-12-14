package com.utn.vinoteca.features.product.dto;

import com.utn.vinoteca.features.productImage.dto.ProductImageResponseDTO;
import jakarta.validation.constraints.NotBlank;
import lombok.*;
import org.hibernate.annotations.SecondaryRow;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ProductResponseDTO{

    private UUID externalId;
    private String name;
    private String description;
    private Boolean active;

    private UUID supplierId;
    private String supplierName;

    private UUID categoryId;
    private String categoryName;

    private UUID brandId;
    private String brandName;

    private String principalImagePath;
    private List<ProductImageResponseDTO> images;

    /**
     * Precio de la variante activa más económica entre las que tienen stock.
     * Si ninguna tiene stock, el de la variante activa más económica (el
     * producto se muestra como "Sin stock" pero con su precio). Es null solo
     * cuando el producto no tiene variantes activas.
     */
    private BigDecimal minPrice;

    /** true si el producto tiene al menos una variante activa. */
    private Boolean hasActiveVariants;

    /**
     * Unidades disponibles sumando todas las variantes activas. Las unidades
     * de pedidos pendientes de pago ya están descontadas: vuelven a contarse
     * si el pedido se cancela o vence.
     */
    private Integer availableStock;

    /** true si availableStock es mayor a cero. */
    private Boolean available;

}


