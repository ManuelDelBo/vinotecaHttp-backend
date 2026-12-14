package com.utn.vinoteca.features.product.service;

import com.utn.vinoteca.features.stockMovement.service.IStockService;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.product.repository.ProductRepository;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Centraliza la desactivacion en cascada de productos y variantes cuando se
 * elimina logicamente una categoria, marca o proveedor.
 */
@Service
@RequiredArgsConstructor
public class ProductCascadeService {

    private final ProductRepository productRepository;
    private final IStockService stockService;

    public long countByCategory(UUID categoryExternalId) {
        return productRepository.countByCategory_ExternalId(categoryExternalId);
    }

    public long countByBrand(UUID brandExternalId) {
        return productRepository.countByBrand_ExternalId(brandExternalId);
    }

    public long countBySupplier(UUID supplierExternalId) {
        return productRepository.countBySupplier_ExternalId(supplierExternalId);
    }

    @Transactional
    public void deactivateByCategory(UUID categoryExternalId) {
        deactivate(productRepository.findByCategory_ExternalId(categoryExternalId));
    }

    @Transactional
    public void deactivateByBrand(UUID brandExternalId) {
        deactivate(productRepository.findByBrand_ExternalId(brandExternalId));
    }

    @Transactional
    public void deactivateBySupplier(UUID supplierExternalId) {
        deactivate(productRepository.findBySupplier_ExternalId(supplierExternalId));
    }

    private void deactivate(List<ProductEntity> products) {
        // Mismo orden de bloqueo que el checkout y las cancelaciones: evita un
        // interbloqueo si alguien esta comprando estas variantes ahora mismo.
        stockService.lockVariantsForUpdate(products.stream()
                .filter(product -> product.getProductVariants() != null)
                .flatMap(product -> product.getProductVariants().stream())
                .map(ProductVariantEntity::getExternalId)
                .toList());

        for (ProductEntity product : products) {
            product.setActive(false);

            List<ProductVariantEntity> variants = product.getProductVariants();
            if (variants != null) {
                variants.forEach(variant -> variant.setActive(false));
            }
        }
    }
}
