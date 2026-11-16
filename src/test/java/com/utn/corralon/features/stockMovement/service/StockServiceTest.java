package com.utn.corralon.features.stockMovement.service;

import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.productVariant.repository.ProductVariantRepository;
import com.utn.corralon.features.stockMovement.entity.StockMovementEntity;
import com.utn.corralon.features.stockMovement.enums.StockMovementType;
import com.utn.corralon.features.stockMovement.repository.StockMovementRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StockServiceTest {

    @Mock
    private ProductVariantRepository productVariantRepository;

    @Mock
    private StockMovementRepository stockMovementRepository;

    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private StockService stockService;

    private UUID variantId;

    @BeforeEach
    void setUp() {
        variantId = UUID.randomUUID();
    }

    @Test
    void registerEntry_shouldIncreaseStockAndRecordMovement() {
        ProductVariantEntity variant = variant(10, true);
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.of(variant));

        ProductVariantEntity result = stockService.registerEntry(
                variantId, 5, "Compra de mercaderia", 7L);

        assertThat(result).isSameAs(variant);
        assertThat(variant.getStock()).isEqualTo(15);

        StockMovementEntity movement = captureMovement();
        assertThat(movement.getType()).isEqualTo(StockMovementType.ENTRY);
        assertThat(movement.getQuantity()).isEqualTo(5);
        assertThat(movement.getResultingStock()).isEqualTo(15);
        assertThat(movement.getOrderId()).isNull();
        assertThat(movement.getOrderItemId()).isNull();
        assertThat(movement.getCreatedByUserId()).isEqualTo(7L);
        assertThat(movement.getVariant()).isSameAs(variant);
        assertThat(movement.getMovementDate()).isNotNull();

        verify(productVariantRepository).save(variant);
    }

    @Test
    void registerSale_shouldDecreaseStockAndTraceOrderItemAndUser() {
        ProductVariantEntity variant = variant(10, true);
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.of(variant));

        stockService.registerSale(variantId, 3, 100L, 200L, 5L,
                "Stock discounted by order creation");

        assertThat(variant.getStock()).isEqualTo(7);

        StockMovementEntity movement = captureMovement();
        assertThat(movement.getType()).isEqualTo(StockMovementType.SALE);
        assertThat(movement.getQuantity()).isEqualTo(3);
        assertThat(movement.getResultingStock()).isEqualTo(7);
        assertThat(movement.getOrderId()).isEqualTo(100L);
        assertThat(movement.getOrderItemId()).isEqualTo(200L);
        assertThat(movement.getCreatedByUserId()).isEqualTo(5L);
    }

    @Test
    void registerSale_shouldRejectInsufficientStockWithoutSaving() {
        ProductVariantEntity variant = variant(2, true);
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.of(variant));

        assertThatThrownBy(() -> stockService.registerSale(
                variantId, 3, 100L, 200L, 5L, "Stock discounted by order creation"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Insufficient stock");

        assertThat(variant.getStock()).isEqualTo(2);
        verify(productVariantRepository, never()).save(any(ProductVariantEntity.class));
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    void registerSale_shouldRejectInactiveVariant() {
        ProductVariantEntity variant = variant(10, false);
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.of(variant));

        assertThatThrownBy(() -> stockService.registerSale(
                variantId, 1, 100L, 200L, 5L, "Stock discounted by order creation"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Product variant is inactive");

        verify(productVariantRepository, never()).save(any(ProductVariantEntity.class));
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    void registerAdjustment_shouldApplyPositiveDelta() {
        ProductVariantEntity variant = variant(10, true);
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.of(variant));

        stockService.registerAdjustment(variantId, 4, "Correccion de inventario", 9L);

        assertThat(variant.getStock()).isEqualTo(14);

        StockMovementEntity movement = captureMovement();
        assertThat(movement.getType()).isEqualTo(StockMovementType.ADJUSTMENT);
        assertThat(movement.getQuantity()).isEqualTo(4);
        assertThat(movement.getResultingStock()).isEqualTo(14);
        assertThat(movement.getCreatedByUserId()).isEqualTo(9L);
        assertThat(movement.getOrderId()).isNull();
    }

    @Test
    void registerAdjustment_shouldApplyNegativeDelta() {
        ProductVariantEntity variant = variant(10, true);
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.of(variant));

        stockService.registerAdjustment(variantId, -4, "Correccion de inventario", 9L);

        assertThat(variant.getStock()).isEqualTo(6);

        StockMovementEntity movement = captureMovement();
        assertThat(movement.getType()).isEqualTo(StockMovementType.ADJUSTMENT);
        assertThat(movement.getQuantity()).isEqualTo(-4);
        assertThat(movement.getResultingStock()).isEqualTo(6);
    }

    @Test
    void registerAdjustment_shouldRejectNegativeResultingStock() {
        ProductVariantEntity variant = variant(2, true);
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.of(variant));

        assertThatThrownBy(() -> stockService.registerAdjustment(
                variantId, -3, "Correccion de inventario", 9L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Stock cannot be negative");

        assertThat(variant.getStock()).isEqualTo(2);
        verify(productVariantRepository, never()).save(any(ProductVariantEntity.class));
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    void registerAdjustment_shouldRejectZeroDelta() {
        assertThatThrownBy(() -> stockService.registerAdjustment(
                variantId, 0, "Correccion de inventario", 9L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Adjustment quantity cannot be zero");

        verifyNoInteractions(productVariantRepository);
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    void restoreStock_shouldIncreaseStockEvenIfVariantIsInactive() {
        ProductVariantEntity variant = variant(5, false);
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.of(variant));

        stockService.restoreStock(variantId, 2, 300L, 400L, 11L,
                "Stock restored by order cancellation");

        assertThat(variant.getStock()).isEqualTo(7);

        StockMovementEntity movement = captureMovement();
        assertThat(movement.getType()).isEqualTo(StockMovementType.CANCELLATION);
        assertThat(movement.getQuantity()).isEqualTo(2);
        assertThat(movement.getResultingStock()).isEqualTo(7);
        assertThat(movement.getOrderId()).isEqualTo(300L);
        assertThat(movement.getOrderItemId()).isEqualTo(400L);
        assertThat(movement.getCreatedByUserId()).isEqualTo(11L);
    }

    @Test
    void registerEntry_shouldRejectNonPositiveQuantity() {
        assertThatThrownBy(() -> stockService.registerEntry(
                variantId, 0, "Compra de mercaderia", 7L))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Entry quantity must be greater than zero");

        verifyNoInteractions(productVariantRepository);
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    void shouldRejectUnknownVariant() {
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> stockService.registerEntry(
                variantId, 1, "Compra de mercaderia", 7L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining(variantId.toString());

        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    void registerSale_shouldRereadVariantUnderLockBeforeValidatingStock() {
        ProductVariantEntity variant = variant(1, true);
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.of(variant));

        // Simula que la relectura bajo lock trae el stock confirmado por otra
        // transaccion: la unidad que estaba en memoria ya se vendio.
        Mockito.doAnswer(invocation -> {
            variant.setStock(0);
            return null;
        }).when(entityManager).refresh(variant, LockModeType.PESSIMISTIC_WRITE);

        assertThatThrownBy(() -> stockService.registerSale(
                variantId, 1, 100L, 200L, 5L, "Stock discounted by order creation"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("Insufficient stock");

        InOrder inOrder = Mockito.inOrder(productVariantRepository, entityManager);
        inOrder.verify(productVariantRepository).findByExternalId(variantId);
        inOrder.verify(entityManager).flush();
        inOrder.verify(entityManager).refresh(variant, LockModeType.PESSIMISTIC_WRITE);

        verify(productVariantRepository, never()).save(any(ProductVariantEntity.class));
        verifyNoInteractions(stockMovementRepository);
    }

    @Test
    void registerSale_shouldNotRereadVariantAlreadyLockedByThisTransaction() {
        ProductVariantEntity variant = variant(10, true);
        when(productVariantRepository.findByExternalId(variantId))
                .thenReturn(Optional.of(variant));
        when(entityManager.getLockMode(variant)).thenReturn(LockModeType.PESSIMISTIC_WRITE);

        stockService.registerSale(variantId, 3, 100L, 200L, 5L,
                "Stock discounted by order creation");

        assertThat(variant.getStock()).isEqualTo(7);
        verify(entityManager, never()).flush();
        verify(entityManager, never()).refresh(any(), any(LockModeType.class));
    }

    @Test
    void lockVariantsForUpdate_shouldLockDistinctVariantsInAscendingOrder() {
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID second = UUID.fromString("00000000-0000-0000-0000-000000000002");
        ProductVariantEntity firstVariant = ProductVariantEntity.builder().externalId(first).stock(1).build();
        ProductVariantEntity secondVariant = ProductVariantEntity.builder().externalId(second).stock(1).build();

        when(productVariantRepository.findByExternalId(first))
                .thenReturn(Optional.of(firstVariant));
        when(productVariantRepository.findByExternalId(second))
                .thenReturn(Optional.of(secondVariant));

        stockService.lockVariantsForUpdate(List.of(second, first, second));

        InOrder inOrder = Mockito.inOrder(entityManager);
        inOrder.verify(entityManager).refresh(firstVariant, LockModeType.PESSIMISTIC_WRITE);
        inOrder.verify(entityManager).refresh(secondVariant, LockModeType.PESSIMISTIC_WRITE);

        verify(productVariantRepository, Mockito.times(1)).findByExternalId(first);
        verify(productVariantRepository, Mockito.times(1)).findByExternalId(second);
        verifyNoInteractions(stockMovementRepository);
    }

    private ProductVariantEntity variant(int stock, boolean active) {
        return ProductVariantEntity.builder()
                .externalId(variantId)
                .stock(stock)
                .active(active)
                .build();
    }

    private StockMovementEntity captureMovement() {
        ArgumentCaptor<StockMovementEntity> captor =
                ArgumentCaptor.forClass(StockMovementEntity.class);
        verify(stockMovementRepository).save(captor.capture());
        return captor.getValue();
    }
}
