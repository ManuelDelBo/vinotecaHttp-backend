package com.utn.corralon.features.stockMovement.repository;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.stockMovement.entity.StockMovementEntity;
import com.utn.corralon.features.stockMovement.enums.StockMovementType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

@Repository
public interface StockMovementRepository extends JpaRepository<StockMovementEntity, Long>, JpaSpecificationExecutor<StockMovementEntity> {
    List<StockMovementEntity> findByVariantExternalId(UUID variantId);
    Page<StockMovementEntity> findByVariantExternalId(UUID variantId, Pageable pageable);
    StockMovementEntity findByExternalId(UUID externalId);
    List<StockMovementEntity> findByVariantExternalIdAndTypeInOrderByMovementDateDescIdDesc(UUID variantId,
                                                                                          Collection<StockMovementType> types);
}
