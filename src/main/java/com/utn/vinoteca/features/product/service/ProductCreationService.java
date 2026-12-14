package com.utn.vinoteca.features.product.service;

import com.utn.vinoteca.features.product.dto.NewVariantDTO;
import com.utn.vinoteca.features.product.dto.ProductResponseDTO;
import com.utn.vinoteca.features.product.dto.ProductWithVariantsRequestDTO;
import com.utn.vinoteca.features.productVariant.dto.ProductVariantRequestDTO;
import com.utn.vinoteca.features.productVariant.service.IProductVariantService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Alta de un producto con sus variantes en UNA transaccion: si una variante
 * no se puede crear (datos invalidos, atributo repetido), no queda creado ni
 * el producto ni ninguna de las otras variantes, y el alta se puede
 * reintentar tal cual.
 */
@Service
@RequiredArgsConstructor
public class ProductCreationService {

    private final IProductService productService;
    private final IProductVariantService productVariantService;

    @Transactional
    public ProductResponseDTO createWithVariants(ProductWithVariantsRequestDTO request, String username) {
        ProductResponseDTO product = productService.create(request.getProduct());

        for (NewVariantDTO variant : request.getVariants()) {
            productVariantService.create(ProductVariantRequestDTO.builder()
                    .attribute(variant.getAttribute())
                    .price(variant.getPrice())
                    .stock(variant.getStock())
                    .initialCost(variant.getInitialCost())
                    .wholesalePrice(variant.getWholesalePrice())
                    .wholesaleMinQty(variant.getWholesaleMinQty())
                    .productId(product.getExternalId())
                    .build(), username);
        }

        return product;
    }
}
