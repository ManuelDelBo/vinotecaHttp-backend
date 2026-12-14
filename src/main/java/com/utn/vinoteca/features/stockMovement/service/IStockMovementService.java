package com.utn.vinoteca.features.stockMovement.service;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.vinoteca.features.stockMovement.dto.StockMovementResponseDTO;

import java.util.List;
import java.util.UUID;

public interface IStockMovementService {
    Page<StockMovementResponseDTO> getMovementsByVariant(UUID variantId, Pageable pageable);
    StockMovementResponseDTO getMovementById(UUID externalId);
}
