package com.utn.corralon.features.product.service;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.corralon.features.product.specification.ProductListingFilter;
import com.utn.corralon.features.product.dto.ProductDeleteResponseDTO;
import com.utn.corralon.features.product.dto.ProductRequestDTO;
import com.utn.corralon.features.product.dto.ProductResponseDTO;


import java.util.List;
import java.util.UUID;

public interface IProductService {
    ProductResponseDTO getById(UUID externalId);
    ProductResponseDTO getInactiveByExternalId(UUID externalId);
    Page<ProductResponseDTO> search(ProductListingFilter filter, Pageable pageable);
    ProductResponseDTO create(ProductRequestDTO productRequestDTO);
    ProductResponseDTO update(UUID externalId,
                              ProductRequestDTO productRequestDTO);
    ProductDeleteResponseDTO delete(UUID externalId);
    /**
     * Activa un producto.
     *
     * @param activateVariants si es true, reactiva tambien sus variantes inactivas
     * @return cantidad de variantes reactivadas
     */
    int activate(UUID externalId, boolean activateVariants);

    /**
     * Busqueda del catalogo publico: productos activos con al menos una
     * variante activa, ordenados con los que tienen stock primero.
     */
    Page<ProductResponseDTO> searchCatalog(ProductListingFilter filter, Pageable pageable);
    Page<ProductResponseDTO> getInactive(ProductListingFilter filter, Pageable pageable);
}
