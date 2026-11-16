package com.utn.corralon.integration;

import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * STK-02. Editar o desactivar una variante no debe reescribir su stock: si
 * mientras tanto se confirmo una venta, esa venta no se puede perder.
 *
 * Secuencia: una transaccion carga la variante (como hace la gestion al
 * editarla), otra transaccion descuenta stock y confirma, y recien entonces
 * la primera guarda su cambio.
 */
class VariantEditStockIntegrationTest extends AbstractMySqlIntegrationTest {

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void changingThePrice_doesNotOverwriteAStockSoldMeanwhile() {
        ProductVariantEntity variant = createVariant(5);

        transaction().executeWithoutResult(status -> {
            ProductVariantEntity loaded = productVariantRepository.findById(variant.getId()).orElseThrow();
            assertThat(loaded.getStock()).isEqualTo(5);

            sellFromAnotherTransaction(variant, 3);

            loaded.setPrice(new BigDecimal("250.00"));
            productVariantRepository.save(loaded);
        });

        ProductVariantEntity result = reload(variant);
        assertThat(result.getPrice()).isEqualByComparingTo("250.00");
        assertThat(result.getStock()).as("stock tras la venta concurrente").isEqualTo(3);
    }

    @Test
    void deactivatingAVariant_doesNotOverwriteAStockSoldMeanwhile() {
        ProductVariantEntity variant = createVariant(5);

        transaction().executeWithoutResult(status -> {
            ProductVariantEntity loaded = productVariantRepository.findById(variant.getId()).orElseThrow();

            sellFromAnotherTransaction(variant, 4);

            loaded.setActive(false);
            productVariantRepository.save(loaded);
        });

        ProductVariantEntity result = reload(variant);
        assertThat(result.getActive()).isFalse();
        assertThat(result.getStock()).as("stock tras la venta concurrente").isEqualTo(4);
    }

    private void sellFromAnotherTransaction(ProductVariantEntity variant, int newStock) {
        TransactionTemplate requiresNew = transaction();
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        requiresNew.executeWithoutResult(status ->
                entityManager
                        .createQuery("UPDATE ProductVariantEntity v SET v.stock = :stock WHERE v.id = :id")
                        .setParameter("stock", newStock)
                        .setParameter("id", variant.getId())
                        .executeUpdate());
    }
}
