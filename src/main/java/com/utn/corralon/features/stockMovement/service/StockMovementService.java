package com.utn.corralon.features.stockMovement.service;

import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.corralon.config.PageRequests;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.features.stockMovement.dto.StockMovementResponseDTO;
import com.utn.corralon.features.stockMovement.entity.StockMovementEntity;
import com.utn.corralon.features.stockMovement.mapper.StockMovementMapper;
import com.utn.corralon.features.stockMovement.repository.StockMovementRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class StockMovementService implements IStockMovementService {

    private final StockMovementRepository stockMovementRepository;
    private final StockMovementMapper stockMovementMapper;

    // Los movimientos se crean desde StockService.
    // Este servicio es solo para consulta.
    @Override
    public Page<StockMovementResponseDTO> getMovementsByVariant(UUID variantId, Pageable pageable) {
        Sort newestFirst = Sort.by(Sort.Order.desc("movementDate"), Sort.Order.desc("id"));

        return stockMovementRepository.findByVariantExternalId(variantId, PageRequests.of(pageable, newestFirst))
                .map(stockMovementMapper::toResponse);
    }

    @Override
    public StockMovementResponseDTO getMovementById(UUID externalId) {
        StockMovementEntity entity = stockMovementRepository.findByExternalId(externalId);
        if (entity == null) {
            throw new ResourceNotFoundException("Stock movement not found with ID: ", externalId);
        }
        return stockMovementMapper.toResponse(entity);
    }
}
