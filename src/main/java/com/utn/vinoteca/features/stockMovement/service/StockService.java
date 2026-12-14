package com.utn.vinoteca.features.stockMovement.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.cost.CostCalculator;
import com.utn.vinoteca.features.cost.CostSource;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.productVariant.repository.ProductVariantRepository;
import com.utn.vinoteca.features.stockMovement.entity.StockMovementEntity;
import com.utn.vinoteca.features.stockMovement.enums.StockMovementType;
import com.utn.vinoteca.features.stockMovement.repository.StockMovementRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class StockService implements IStockService {

    private final ProductVariantRepository productVariantRepository;
    private final StockMovementRepository stockMovementRepository;
    private final EntityManager entityManager;

    @Override
    @Transactional
    public ProductVariantEntity registerInitialStock(UUID variantExternalId,
                                                     Integer quantity,
                                                     String reason,
                                                     Long createdByUserId) {
        int entryQuantity = requirePositive(quantity, "Entry quantity");
        ProductVariantEntity variant = getActiveVariantForUpdate(variantExternalId);

        return applyMovement(variant, entryQuantity, movement(StockMovementType.ENTRY, entryQuantity, reason,
                createdByUserId).unitCost(variant.getAverageCost()));
    }

    @Override
    @Transactional
    public PurchaseResult registerPurchase(Purchase purchase, Long createdByUserId) {
        int quantity = requirePositive(purchase.quantity(), "Entry quantity");
        BigDecimal unitCost = purchase.unitCost();
        if (unitCost == null || unitCost.signum() <= 0) {
            throw new BusinessRuleException("El costo unitario es obligatorio y debe ser mayor que cero.");
        }

        ProductVariantEntity variant = getActiveVariantForUpdate(purchase.variantId());
        BigDecimal previous = variant.getAverageCost();

        // Con unidades de costo desconocido no hay promedio posible: primero hay que cargar su costo.
        if (variant.getStock() > 0 && previous == null) {
            throw new BusinessRuleException("La variante tiene stock sin costo conocido: cargá primero su costo inicial.");
        }

        CostSource source = variant.getStock() == 0
                ? CostSource.PURCHASE
                : CostSource.combine(variant.getCostSource(), CostSource.PURCHASE);
        variant.setAverageCost(CostCalculator.weightedAverage(variant.getStock(), previous, quantity, unitCost));
        variant.setCostSource(source);

        applyMovement(variant, quantity, movement(StockMovementType.ENTRY, quantity, purchase.note(), createdByUserId)
                .unitCost(unitCost)
                .supplierId(purchase.supplierId())
                .receivedOn(purchase.receivedOn()));

        return new PurchaseResult(variant, previous);
    }

    @Override
    @Transactional
    public ProductVariantEntity registerSale(UUID variantExternalId,
                                             Integer quantity,
                                             Long orderId,
                                             Long orderItemId,
                                             Long createdByUserId,
                                             String reason) {
        int saleQuantity = requirePositive(quantity, "Sale quantity");
        ProductVariantEntity variant = getVariantForUpdate(variantExternalId);

        if (!Boolean.TRUE.equals(variant.getActive())) {
            throw new BusinessRuleException("Product variant is inactive");
        }
        if (variant.getStock() < saleQuantity) {
            throw new BusinessRuleException("Insufficient stock");
        }

        // La salida conserva el costo promedio vigente (null si no se conoce).
        return applyMovement(variant, -saleQuantity, movement(StockMovementType.SALE, saleQuantity, reason, createdByUserId)
                .orderId(orderId)
                .orderItemId(orderItemId)
                .unitCost(variant.getAverageCost()));
    }

    @Override
    @Transactional
    public ProductVariantEntity restoreStock(UUID variantExternalId,
                                             Integer quantity,
                                             Long orderId,
                                             Long orderItemId,
                                             Long createdByUserId,
                                             String reason,
                                             BigDecimal unitCost,
                                             CostSource costSource) {
        int restoreQuantity = requirePositive(quantity, "Restore quantity");

        // Una devolucion debe poder reponer stock aunque la variante este inactiva.
        ProductVariantEntity variant = getVariantForUpdate(variantExternalId);

        returnAtCost(variant, restoreQuantity, unitCost, costSource);

        return applyMovement(variant, restoreQuantity, movement(StockMovementType.CANCELLATION, restoreQuantity, reason,
                createdByUserId)
                .orderId(orderId)
                .orderItemId(orderItemId)
                .unitCost(unitCost));
    }

    @Override
    @Transactional
    public ProductVariantEntity registerAdjustment(UUID variantExternalId,
                                                   Integer quantityDelta,
                                                   String reason,
                                                   Long createdByUserId) {
        return registerAdjustment(variantExternalId, quantityDelta, reason, createdByUserId, null);
    }

    @Override
    @Transactional
    public ProductVariantEntity registerAdjustment(UUID variantExternalId,
                                                   Integer quantityDelta,
                                                   String reason,
                                                   Long createdByUserId,
                                                   Integer expectedStock) {
        int delta = requireNonZero(quantityDelta, "Adjustment quantity");
        ProductVariantEntity variant = getActiveVariantForUpdate(variantExternalId);

        // Con el lock tomado y el stock real leido: si no es el que el usuario
        // veia, la diferencia que calculo ya no lleva al valor que queria.
        if (expectedStock != null && !expectedStock.equals(variant.getStock())) {
            throw new BusinessRuleException(
                    "El stock cambió mientras preparabas el ajuste: ahora es "
                            + variant.getStock() + ". Revisá el valor y confirmá de nuevo.");
        }

        // Un ajuste no es una compra: las unidades entran o salen al promedio vigente, que no cambia.
        return applyMovement(variant, delta, movement(StockMovementType.ADJUSTMENT, delta, reason, createdByUserId)
                .unitCost(variant.getAverageCost()));
    }

    @Override
    @Transactional
    public void lockVariantsForUpdate(Collection<UUID> variantExternalIds) {
        if (variantExternalIds == null) {
            return;
        }

        variantExternalIds.stream()
                .distinct()
                .sorted()
                .forEach(this::getVariantForUpdate);
    }

    /**
     * Reingreso de unidades que ya habian salido: se promedian con el costo que tenian entonces. Sin ese dato, o con
     * stock actual de costo desconocido, el promedio no se toca (no se inventa).
     */
    private void returnAtCost(ProductVariantEntity variant, int quantity, BigDecimal unitCost, CostSource costSource) {
        if (unitCost == null || (variant.getStock() > 0 && variant.getAverageCost() == null)) {
            return;
        }

        CostSource source = variant.getStock() == 0
                ? costSource
                : CostSource.combine(variant.getCostSource(), costSource);
        variant.setAverageCost(CostCalculator.weightedAverage(
                variant.getStock(), variant.getAverageCost(), quantity, unitCost));
        variant.setCostSource(source);
    }

    private StockMovementEntity.StockMovementEntityBuilder movement(StockMovementType type, int quantity,
                                                                    String reason, Long createdByUserId) {
        return StockMovementEntity.builder()
                .movementDate(AppTime.now())
                .type(type)
                .quantity(quantity)
                .reason(reason)
                .createdByUserId(createdByUserId);
    }

    private ProductVariantEntity applyMovement(ProductVariantEntity variant,
                                               int stockDelta,
                                               StockMovementEntity.StockMovementEntityBuilder movement) {
        int resultingStock = variant.getStock() + stockDelta;
        if (resultingStock < 0) {
            throw new BusinessRuleException("Stock cannot be negative");
        }

        variant.setStock(resultingStock);
        productVariantRepository.save(variant);

        stockMovementRepository.save(movement
                .variant(variant)
                .resultingStock(resultingStock)
                .averageCostAfter(variant.getAverageCost())
                .build());
        return variant;
    }

    private ProductVariantEntity getActiveVariantForUpdate(UUID variantExternalId) {
        ProductVariantEntity variant = getVariantForUpdate(variantExternalId);
        if (!Boolean.TRUE.equals(variant.getActive())) {
            // Mantiene el comportamiento historico de buscar solo variantes activas.
            throw new ResourceNotFoundException("Product variant not found with ID:", variantExternalId);
        }
        return variant;
    }

    private ProductVariantEntity getVariantForUpdate(UUID variantExternalId) {
        ProductVariantEntity variant = productVariantRepository.findByExternalId(variantExternalId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Product variant not found with ID:", variantExternalId));

        // La variante suele estar ya cargada en esta transaccion (por ejemplo a
        // traves de un item del carrito o del pedido) con el stock que tenia
        // en ese momento. Una consulta JPQL con lock devuelve esa misma
        // instancia SIN actualizar sus datos, asi que otra transaccion pudo
        // vender unidades mientras esperabamos y no nos enterariamos.
        //
        // Por eso el lock se toma con refresh: emite SELECT ... FOR UPDATE por
        // ID y pisa el estado en memoria con el valor confirmado en la base.
        //
        // Si esta transaccion ya tiene el lock, la instancia ya esta
        // actualizada y nadie mas pudo modificar la fila: no se relee. (En ese
        // caso Hibernate emitiria un SELECT sin lock, que bajo REPEATABLE READ
        // devuelve la foto vieja de la transaccion.)
        if (entityManager.getLockMode(variant) != LockModeType.PESSIMISTIC_WRITE) {
            // El flush previo evita que refresh descarte cambios propios aun
            // no enviados a la base.
            entityManager.flush();
            entityManager.refresh(variant, LockModeType.PESSIMISTIC_WRITE);
        }

        return variant;
    }

    private int requirePositive(Integer quantity, String label) {
        if (quantity == null || quantity <= 0) {
            throw new BusinessRuleException(label + " must be greater than zero");
        }
        return quantity;
    }

    private int requireNonZero(Integer quantity, String label) {
        if (quantity == null || quantity == 0) {
            throw new BusinessRuleException(label + " cannot be zero");
        }
        return quantity;
    }
}
