package com.utn.vinoteca.features.cost;

import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.cost.dto.CostHistoryDTO;
import com.utn.vinoteca.features.cost.dto.CostHistoryEntryDTO;
import com.utn.vinoteca.features.stockMovement.entity.StockMovementEntity;
import com.utn.vinoteca.features.stockMovement.enums.StockMovementType;
import com.utn.vinoteca.features.stockMovement.repository.StockMovementRepository;
import com.utn.vinoteca.features.supplier.repository.SupplierRepository;
import com.utn.vinoteca.features.cost.dto.VariantCostDTO;
import com.utn.vinoteca.features.product.entity.ProductEntity;
import com.utn.vinoteca.features.productVariant.entity.ProductVariantEntity;
import com.utn.vinoteca.features.productVariant.repository.ProductVariantRepository;
import com.utn.vinoteca.features.supplier.entity.SupplierEntity;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class CostService {

    private final ProductVariantRepository variantRepository;
    private final UserRepository userRepository;
    private final StockMovementRepository movementRepository;
    private final SupplierRepository supplierRepository;

    public CostService(ProductVariantRepository variantRepository,
                       UserRepository userRepository, StockMovementRepository movementRepository,
                       SupplierRepository supplierRepository) {
        this.movementRepository = movementRepository;
        this.supplierRepository = supplierRepository;
        this.variantRepository = variantRepository;
        this.userRepository = userRepository;
    }

    /** Todas las variantes (tambien las inactivas, que pueden tener stock), ordenadas por producto. */
    @Transactional(readOnly = true)
    public List<VariantCostDTO> getVariantCosts() {
        return variantRepository.findAll().stream()
                .map(this::toDTO)
                .sorted(Comparator.comparing(VariantCostDTO::productName, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(VariantCostDTO::attribute, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(VariantCostDTO::variantId))
                .toList();
    }

    @Transactional(readOnly = true)
    public VariantCostDTO getVariantCost(UUID variantId) {
        return variantRepository.findByExternalId(variantId)
                .map(this::toDTO)
                .orElseThrow(() -> new ResourceNotFoundException("Product variant not found with ID:", variantId));
    }

    /** Costo inicial, promedio actual, y los ingresos y ajustes (ventas y cancelaciones no son ingresos). */
    @Transactional(readOnly = true)
    public CostHistoryDTO getHistory(UUID variantId) {
        ProductVariantEntity variant = variantRepository.findByExternalId(variantId).orElseThrow(
                () -> new ResourceNotFoundException("Product variant not found with ID:", variantId));
        List<StockMovementEntity> movements = movementRepository.findByVariantExternalIdAndTypeInOrderByMovementDateDescIdDesc(
                variantId, List.of(StockMovementType.ENTRY, StockMovementType.ADJUSTMENT));

        Set<Long> userIds = new HashSet<>();
        movements.forEach(movement -> userIds.add(movement.getCreatedByUserId()));
        userIds.add(variant.getCostInitializedByUserId());
        userIds.remove(null);
        Map<Long, String> users = userRepository.findAllById(userIds).stream()
                .collect(Collectors.toMap(UserEntity::getId, user -> user.getName() + " " + user.getLastName()));

        Map<Long, String> suppliers = supplierRepository.findAllById(movements.stream()
                        .map(StockMovementEntity::getSupplierId).filter(Objects::nonNull).distinct().toList()).stream()
                .collect(Collectors.toMap(SupplierEntity::getId, SupplierEntity::getName));

        return new CostHistoryDTO(toDTO(variant), users.get(variant.getCostInitializedByUserId()),
                movements.stream().map(movement -> toEntry(movement, users, suppliers)).toList());
    }

    private CostHistoryEntryDTO toEntry(StockMovementEntity movement, Map<Long, String> users, Map<Long, String> suppliers) {
        CostHistoryEntryDTO.Kind kind = movement.getType() == StockMovementType.ADJUSTMENT ? CostHistoryEntryDTO.Kind.ADJUSTMENT
                : movement.getReceivedOn() != null ? CostHistoryEntryDTO.Kind.PURCHASE
                : movement.getUnitCost() != null ? CostHistoryEntryDTO.Kind.INITIAL_STOCK
                : CostHistoryEntryDTO.Kind.UNCOSTED_ENTRY;

        return new CostHistoryEntryDTO(kind, movement.getMovementDate(), movement.getReceivedOn(), movement.getQuantity(),
                kind == CostHistoryEntryDTO.Kind.ADJUSTMENT ? null : movement.getUnitCost(), movement.getAverageCostAfter(),
                suppliers.get(movement.getSupplierId()), users.get(movement.getCreatedByUserId()), movement.getReason());
    }

    private VariantCostDTO toDTO(ProductVariantEntity variant) {
        ProductEntity product = variant.getProduct();
        SupplierEntity supplier = product.getSupplier();

        return new VariantCostDTO(variant.getExternalId(), product.getExternalId(), product.getName(), variant.getAttribute(),
                Boolean.TRUE.equals(variant.getActive()), variant.getStock(), variant.getPrice(),
                variant.getAverageCost(), variant.getCostSource(),
                variant.getInitialCost(), variant.getInitialCostSource(),
                variant.getCostInitializedAt(),
                supplier == null ? null : supplier.getExternalId(), supplier == null ? null : supplier.getName());
    }
}
