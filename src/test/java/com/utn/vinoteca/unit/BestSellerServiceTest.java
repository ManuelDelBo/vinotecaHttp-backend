package com.utn.vinoteca.unit;

import com.utn.vinoteca.features.catalog.service.BestSellerService;
import com.utn.vinoteca.features.product.dto.ProductResponseDTO;
import com.utn.vinoteca.features.product.service.IProductService;
import com.utn.vinoteca.features.stats.dto.OperationalStats;
import com.utn.vinoteca.features.stats.repository.OperationalStatsRepository;
import com.utn.vinoteca.features.stats.repository.SaleDimension;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BestSellerServiceTest {

    private final OperationalStatsRepository sales = mock(OperationalStatsRepository.class);
    private final IProductService products = mock(IProductService.class);
    private final BestSellerService service = new BestSellerService(sales, products);

    private static OperationalStatsRepository.Ranked sold(UUID id, long units) {
        return new OperationalStatsRepository.Ranked(false, new OperationalStats.RankingRow(id, "Vino", units, 1));
    }

    private static ProductResponseDTO product(UUID id) {
        ProductResponseDTO dto = mock(ProductResponseDTO.class);
        when(dto.getExternalId()).thenReturn(id);
        return dto;
    }

    @Test
    void keepsTheSalesOrderAndSkipsWhatIsNoLongerOnSale() {
        UUID first = UUID.randomUUID();
        UUID removed = UUID.randomUUID();
        UUID third = UUID.randomUUID();
        when(sales.ranking(eq(SaleDimension.PRODUCT), any(), any()))
                .thenReturn(List.of(sold(first, 9), sold(removed, 5), sold(third, 1)));
        ProductResponseDTO a = product(first);
        ProductResponseDTO c = product(third);
        // El catalogo devuelve en su propio orden y sin el producto dado de baja.
        when(products.searchCatalog(any(), any())).thenReturn(new PageImpl<>(List.of(c, a)));

        assertThat(service.bestSellers(12)).containsExactly(a, c);
        assertThat(service.bestSellers(1)).containsExactly(a);
    }

    @Test
    void withoutSalesThereIsNoRanking() {
        when(sales.ranking(eq(SaleDimension.PRODUCT), any(), any())).thenReturn(List.of());

        assertThat(service.bestSellers(12)).isEmpty();
        verifyNoInteractions(products);
    }
}
