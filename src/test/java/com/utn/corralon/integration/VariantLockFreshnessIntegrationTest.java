package com.utn.corralon.integration;

import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.features.cart.entity.CartEntity;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.stockMovement.entity.StockMovementEntity;
import com.utn.corralon.features.stockMovement.enums.StockMovementType;
import com.utn.corralon.features.stockMovement.service.IStockService;
import com.utn.corralon.features.user.entity.UserEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * STK-01. Verifica, sin depender del azar, que las operaciones de stock usen
 * el valor leido bajo lock y no el que la transaccion ya tenia cargado.
 *
 * Secuencia: una transaccion carga la variante (igual que el checkout, a
 * traves del item del carrito), otra transaccion modifica el stock y
 * confirma, y recien entonces la primera opera sobre el stock.
 */
class VariantLockFreshnessIntegrationTest extends AbstractMySqlIntegrationTest {

    @Autowired
    private IStockService stockService;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void registerSale_rejectsTheSale_whenAnotherTransactionSoldTheLastUnitAfterTheVariantWasLoaded() {
        ProductVariantEntity variant = createVariant(1);
        UserEntity buyer = createBuyerWithCart(variant, 1);

        transaction().executeWithoutResult(status -> {
            ProductVariantEntity loaded = loadVariantThroughCart(buyer);
            assertThat(loaded.getStock()).isEqualTo(1);

            commitStockFromAnotherTransaction(variant, 0);

            assertThatThrownBy(() -> stockService.registerSale(
                    variant.getExternalId(), 1, null, null, null, "Venta de prueba"))
                    .isInstanceOf(BusinessRuleException.class)
                    .hasMessage("Insufficient stock");

            status.setRollbackOnly();
        });

        assertThat(currentStock(variant)).isZero();
        assertThat(movementsOf(variant)).isEmpty();
    }

    @Test
    void restoreStock_addsOnTopOfTheStockCommittedByAnotherTransaction() {
        ProductVariantEntity variant = createVariant(5);
        UserEntity buyer = createBuyerWithCart(variant, 1);

        transaction().executeWithoutResult(status -> {
            ProductVariantEntity loaded = loadVariantThroughCart(buyer);
            assertThat(loaded.getStock()).isEqualTo(5);

            // Otra transaccion vende 2 unidades y confirma.
            commitStockFromAnotherTransaction(variant, 3);

            stockService.restoreStock(
                    variant.getExternalId(), 2, null, null, null, "Devolucion de prueba", null, null);
        });

        assertThat(currentStock(variant)).isEqualTo(5);

        List<StockMovementEntity> movements = movementsOf(variant);
        assertThat(movements).hasSize(1);
        assertThat(movements.get(0).getType()).isEqualTo(StockMovementType.CANCELLATION);
        assertThat(movements.get(0).getResultingStock()).isEqualTo(5);
    }

    /** Inicializa el proxy de la variante con una lectura sin lock, como hace el checkout. */
    private ProductVariantEntity loadVariantThroughCart(UserEntity buyer) {
        CartEntity cart = cartRepository.findByUserForUpdate(buyer).orElseThrow();
        ProductVariantEntity variant = cart.getCartItems().get(0).getProductVariant();
        variant.getExternalId();
        return variant;
    }

    private void commitStockFromAnotherTransaction(ProductVariantEntity variant, int newStock) {
        TransactionTemplate requiresNew = transaction();
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        requiresNew.executeWithoutResult(status -> {
            int updated = entityManager
                    .createQuery("UPDATE ProductVariantEntity v SET v.stock = :stock WHERE v.id = :id")
                    .setParameter("stock", newStock)
                    .setParameter("id", variant.getId())
                    .executeUpdate();
            assertThat(updated).isEqualTo(1);
        });
    }
}
