package com.utn.vinoteca.features.productVariant.repository;

import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface ProductVariantRepository extends JpaRepository<ProductVariantEntity, Long>, JpaSpecificationExecutor<ProductVariantEntity> {

    long countByActiveTrue();

    long countByActiveTrueAndStockLessThanEqual(Integer stock);

    Optional<ProductVariantEntity> findByExternalId(UUID externalId);
    Optional<ProductVariantEntity> findByExternalIdAndActiveTrue(UUID externalId);

    // El bloqueo pesimista de variantes se toma en StockService con
    // EntityManager.refresh(..., PESSIMISTIC_WRITE). No agregar aca una consulta
    // JPQL con @Lock: bloquea la fila pero no actualiza una variante que ya
    // estaba cargada en la transaccion, y el stock en memoria queda viejo.

    /** Variantes ACTIVAS de un producto (para sumarlas de una vez a una promocion). */
    java.util.List<ProductVariantEntity> findByProductIdAndActiveTrueOrderByIdAsc(Long productId);

    boolean existsByProductAndAttribute(ProductEntity product, String attribute);

    Optional<ProductVariantEntity>findByProductAndAttribute(ProductEntity product, String attribute);
}
