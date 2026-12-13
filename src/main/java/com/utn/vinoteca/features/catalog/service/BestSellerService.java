package com.utn.vinoteca.features.catalog.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.product.dto.ProductResponseDTO;
import com.utn.vinoteca.features.product.service.IProductService;
import com.utn.vinoteca.features.product.specification.ProductListingFilter;
import com.utn.vinoteca.features.stats.repository.OperationalStatsRepository;
import com.utn.vinoteca.features.stats.repository.SaleDimension;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Los productos mas vendidos para el publico: el mismo ranking por unidades de las estadisticas (ventas con pago
 * aprobado, de toda la historia), limitado a lo que hoy esta a la venta en el catalogo. No expone unidades ni importes.
 */
@Service
@RequiredArgsConstructor
public class BestSellerService {

    public static final int MAX_LIMIT = 20;
    /** Cuantos puestos del ranking se miran, para poder saltear productos que ya no se venden. */
    private static final int CANDIDATES = 60;

    private final OperationalStatsRepository sales;
    private final IProductService products;

    @Transactional(readOnly = true)
    public List<ProductResponseDTO> bestSellers(int limit) {
        List<UUID> ranked = sales.ranking(SaleDimension.PRODUCT,
                        LocalDateTime.of(2000, 1, 1, 0, 0), AppTime.now().plusDays(1)).stream()
                .map(row -> row.row().id())
                .filter(Objects::nonNull)
                .distinct()
                .limit(CANDIDATES)
                .toList();

        if (ranked.isEmpty()) {
            return List.of();
        }

        Map<UUID, ProductResponseDTO> onSale = products.searchCatalog(
                        new ProductListingFilter(null, null, null, null, ranked, null, null, false, null),
                        PageRequest.of(0, CANDIDATES))
                .getContent().stream()
                .collect(Collectors.toMap(ProductResponseDTO::getExternalId, Function.identity()));

        return ranked.stream()
                .map(onSale::get)
                .filter(Objects::nonNull)
                .limit(Math.max(1, Math.min(limit, MAX_LIMIT)))
                .toList();
    }
}
