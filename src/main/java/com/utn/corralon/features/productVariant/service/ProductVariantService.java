package com.utn.corralon.features.productVariant.service;

import com.utn.corralon.features.stockSettings.StockSettingsService;
import org.springframework.data.web.PagedModel;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.corralon.features.productVariant.specification.StockListingSpecification;
import com.utn.corralon.features.productVariant.dto.StockRowDTO;
import com.utn.corralon.features.productVariant.dto.StockPageDTO;
import com.utn.corralon.config.AppTime;
import com.utn.corralon.config.PageRequests;
import com.utn.corralon.features.cost.CostCalculator;
import com.utn.corralon.features.cost.CostSource;
import com.utn.corralon.features.stockMovement.dto.StockReceiptRequestDTO;
import com.utn.corralon.features.stockMovement.dto.StockReceiptResultDTO;
import com.utn.corralon.features.stockMovement.service.Purchase;
import com.utn.corralon.features.stockMovement.service.PurchaseResult;
import com.utn.corralon.features.supplier.repository.SupplierRepository;
import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.features.product.entity.ProductEntity;
import com.utn.corralon.features.product.repository.ProductRepository;
import com.utn.corralon.features.productVariant.dto.ProductVariantRequestDTO;
import com.utn.corralon.features.productVariant.dto.ProductVariantResponseDTO;
import com.utn.corralon.features.productVariant.entity.ProductVariantEntity;
import com.utn.corralon.features.productVariant.mapper.ProductVariantMapper;
import com.utn.corralon.features.productVariant.repository.ProductVariantRepository;
import com.utn.corralon.features.productVariant.specification.ProductVariantSpecification;
import com.utn.corralon.features.stockMovement.dto.StockMovementRequestDTO;
import com.utn.corralon.features.stockMovement.service.IStockService;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.repository.UserRepository;
import jakarta.transaction.Transactional;
import lombok.AllArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Service
@AllArgsConstructor
public class ProductVariantService implements IProductVariantService {

    private final ProductVariantRepository productVariantRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final SupplierRepository supplierRepository;
    private final IStockService stockService;

    private final ProductVariantMapper productVariantMapper;
    private final StockSettingsService stockSettingsService;

    //CREATE
    @Transactional
    @Override
    public ProductVariantResponseDTO create(ProductVariantRequestDTO productVariantRequestDTO) {
        String username = null;
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated() && !"anonymousUser".equals(authentication.getPrincipal())) {
            username = authentication.getName();
        }
        return create(productVariantRequestDTO, username);
    }

    @Transactional
    @Override
    public ProductVariantResponseDTO create(ProductVariantRequestDTO productVariantRequestDTO, String username) {
        ProductEntity product = productRepository.findByExternalId(productVariantRequestDTO.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found. ID: ", productVariantRequestDTO.getProductId()));

        if (!product.isActive()) {
            throw new BusinessRuleException("Cannot create variant for inactive product");
        }
        if (productVariantRepository.existsByProductAndAttribute(product, productVariantRequestDTO.getAttribute())) {
            throw new BusinessRuleException("Product variant already exists");
        }

        validateWholesaleConfig(productVariantRequestDTO);

        Integer initialStock = productVariantRequestDTO.getStock() != null ? productVariantRequestDTO.getStock() : 0;
        if (initialStock < 0) {
            throw new BusinessRuleException("Stock cannot be negative");
        }

        BigDecimal initialCost = productVariantRequestDTO.getInitialCost();
        // El costo es obligatorio para toda variante nueva, la cree un administrador o un empleado.
        if (initialCost == null) {
            throw new BusinessRuleException("El costo unitario inicial es obligatorio.");
        }

        ProductVariantEntity variant = productVariantMapper.toEntity(productVariantRequestDTO, product);
        variant.setAverageCost(initialCost.setScale(CostCalculator.SCALE));
        variant.setCostSource(CostSource.DECLARED);
        variant.setInitialCost(variant.getAverageCost());
        variant.setInitialCostSource(CostSource.DECLARED);
        variant.setCostInitializedAt(LocalDateTime.now(AppTime.ARGENTINA));
        variant.setCostInitializedByUserId(resolveUserId(username));
        // El stock inicial se inicializa en 0 para que sea StockService el unico
        // responsable de aplicar el incremento de stock y registrar el resultingStock en su movimiento ENTRY.
        variant.setStock(0);
        variant = productVariantRepository.save(variant);

        if (initialStock > 0) {
            variant = stockService.registerInitialStock(
                    variant.getExternalId(),
                    initialStock,
                    "Stock inicial",
                    resolveUserId(username)
            );
        }

        return productVariantMapper.toResponse(variant);
    }

    //UPDATE
    @Transactional
    @Override
    public ProductVariantResponseDTO update(UUID externalId, ProductVariantRequestDTO productVariantRequestDTO) {
        ProductVariantEntity variant = getActiveVariant(externalId);

        ProductEntity product = productRepository
                .findByExternalId(productVariantRequestDTO.getProductId())
                .orElseThrow(() -> new ResourceNotFoundException("Product not found. ID: ", productVariantRequestDTO.getProductId()));
        if (!product.isActive()) {
            throw new BusinessRuleException("Cannot assign inactive product");
        }
        ProductVariantEntity duplicated = productVariantRepository
                .findByProductAndAttribute(product, productVariantRequestDTO.getAttribute())
                .orElse(null);

        if (duplicated != null && !duplicated.getExternalId().equals(variant.getExternalId())) {
            throw new BusinessRuleException("Product variant already exists");
        }

        validateWholesaleConfig(productVariantRequestDTO);

        // El stock solo se modifica a traves de StockService (entradas, ventas,
        // devoluciones y ajustes). Una edicion de variante no debe pisarlo.
        Integer stockBeforeUpdate = variant.getStock();
        productVariantMapper.updateEntity(variant, productVariantRequestDTO, product);
        variant.setStock(stockBeforeUpdate);

        productVariantRepository.save(variant);
        return productVariantMapper.toResponse(variant);
    }

    //DELETE (ACTIVE = FALSE)
    @Transactional
    @Override
    public void delete(UUID externalId) {
        ProductVariantEntity variant = getActiveVariant(externalId);

        variant.setActive(false);
        productVariantRepository.save(variant);
    }

    //activacion para cuando esta active = false
    @Override
    @Transactional
    public void activate(UUID externalId) {
        ProductVariantEntity variant = productVariantRepository.findByExternalId(externalId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Product variant not found with ID: ", externalId));

        if (variant.getActive()) {
            throw new BusinessRuleException("Product variant is already active");
        }

        if (!variant.getProduct().isActive()) {
            throw new BusinessRuleException("Cannot activate variant of inactive product");
        }
        variant.setActive(true);
        productVariantRepository.save(variant);
    }

    //GET BY ID
    @Override
    public ProductVariantResponseDTO getById(UUID externalId) {
        ProductVariantEntity variant = getActiveVariant(externalId);

        return productVariantMapper.toResponse(variant);
    }

    //SEARCH WITH FILTERS (ACTIVES)
    @Override
    public List<ProductVariantResponseDTO> search(String attribute, BigDecimal minPrice, BigDecimal maxPrice, Integer minStock, UUID productId, UUID categoryId, UUID brandId, String productName) {
        Specification<ProductVariantEntity> specification =
                Specification
                        .where(ProductVariantSpecification.hasAttribute(attribute)
                                .and(ProductVariantSpecification.isActive(true))
                                .and(ProductVariantSpecification.hasMinPrice(minPrice))
                                .and(ProductVariantSpecification.hasMaxPrice(maxPrice))
                                .and(ProductVariantSpecification.hasMinStock(minStock))
                                .and(ProductVariantSpecification.hasProduct(productId))
                                .and(ProductVariantSpecification.hasCategory(categoryId))
                                .and(ProductVariantSpecification.hasBrand(brandId))
                                .and(ProductVariantSpecification.hasProductName(productName)));

        return productVariantRepository
                .findAll(specification)
                .stream()
                .map(productVariantMapper::toResponse)
                .toList();
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    @Override
    public StockPageDTO getStock(String search, String idPart, UUID categoryId, UUID brandId, UUID supplierId,
                                 String sort, Pageable pageable) {
        int lowStockThreshold = stockSettingsService.lowStockThreshold();
        Page<StockRowDTO> rows = productVariantRepository
                .findAll(StockListingSpecification.of(search, idPart, categoryId, brandId, supplierId, sort,
                                lowStockThreshold),
                        PageRequests.of(pageable, Sort.unsorted()))
                .map(variant -> {
                    ProductEntity product = variant.getProduct();
                    return new StockRowDTO(productVariantMapper.toResponse(variant),
                            product.getCategory().getExternalId(), product.getCategory().getName(),
                            product.getBrand().getExternalId(), product.getBrand().getName(),
                            product.getSupplier().getExternalId(), product.getSupplier().getName());
                });

        return new StockPageDTO(rows.getContent(),
                new PagedModel.PageMetadata(rows.getSize(), rows.getNumber(), rows.getTotalElements(),
                        rows.getTotalPages()),
                productVariantRepository.countByActiveTrue(),
                productVariantRepository.countByActiveTrueAndStockLessThanEqual(lowStockThreshold),
                lowStockThreshold);
    }

    //GET ALL INACTIVES
    @Override
    public List<ProductVariantResponseDTO> getInactive(String attribute, BigDecimal minPrice, BigDecimal maxPrice, Integer minStock, UUID productId, UUID categoryId, UUID brandId, String productName) {

        Specification<ProductVariantEntity> specification =
                Specification
                        .where(ProductVariantSpecification.hasAttribute(attribute))
                        .and(ProductVariantSpecification.isActive(false))
                        .and(ProductVariantSpecification.hasMinPrice(minPrice))
                        .and(ProductVariantSpecification.hasMaxPrice(maxPrice))
                        .and(ProductVariantSpecification.hasMinStock(minStock))
                        .and(ProductVariantSpecification.hasProduct(productId))
                        .and(ProductVariantSpecification.hasCategory(categoryId))
                        .and(ProductVariantSpecification.hasBrand(brandId))
                        .and(ProductVariantSpecification.hasProductName(productName));

        return productVariantRepository
                .findAll(specification)
                .stream()
                .map(productVariantMapper::toResponse)
                .toList();
    }

    //recepcion de una compra (solo administracion)
    @Transactional
    @Override
    public StockReceiptResultDTO registerReceipt(StockReceiptRequestDTO dto, String username) {
        if (dto.receivedOn().isAfter(LocalDate.now(AppTime.ARGENTINA))) {
            throw new BusinessRuleException("La fecha de ingreso no puede ser futura.");
        }

        Long supplierId = null;
        if (dto.supplierId() != null) {
            supplierId = supplierRepository.findByExternalIdAndActiveTrue(dto.supplierId())
                    .orElseThrow(() -> new ResourceNotFoundException("Supplier not found with ID: ", dto.supplierId()))
                    .getId();
        }

        String note = dto.note() == null || dto.note().isBlank() ? "Ingreso de mercadería" : dto.note().strip();

        PurchaseResult result = stockService.registerPurchase(
                new Purchase(dto.variantId(), dto.quantity(), dto.unitCost(), supplierId, dto.receivedOn(), note),
                resolveUserId(username));
        ProductVariantEntity variant = result.variant();

        return new StockReceiptResultDTO(variant.getExternalId(), variant.getStock(), dto.quantity(), dto.unitCost(),
                result.previousAverageCost(), variant.getAverageCost(), variant.getCostSource());
    }

    /**
     * Quien administra costos tiene que informar el de la variante nueva. El resto puede crearla, pero sin costo y sin
     * stock: cargar mercaderia es una operacion administrativa.
     */
    //Adjust positive or negative - es para correcciones de stock por si hay un error humano
    @Transactional
    @Override
    public ProductVariantResponseDTO adjustStock(StockMovementRequestDTO dto, String username) {
        ProductVariantEntity variant = stockService.registerAdjustment(
                dto.getVariantId(),
                dto.getQuantity(),
                dto.getReason(),
                resolveUserId(username),
                dto.getExpectedStock()
        );

        return productVariantMapper.toResponse(variant);
    }

    //consultar stock
    @Override
    public Integer getAvailableStock(UUID variantId) {
        ProductVariantEntity variant = getActiveVariant(variantId);
        return variant.getStock();
    }


    //metodo interno para vuscar la variante
    private ProductVariantEntity getActiveVariant(UUID variantId) {
        return productVariantRepository.findByExternalIdAndActiveTrue(variantId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Product variant not found with ID:", variantId)
                );
    }

    private Long resolveUserId(String username) {
        if (username == null) {
            return null;
        }
        return userRepository.findByEmail(username)
                .map(UserEntity::getId)
                .orElse(null);
    }

    private void validateWholesaleConfig(ProductVariantRequestDTO dto) {
        boolean hasPrice = dto.getWholesalePrice() != null;
        boolean hasMinQty = dto.getWholesaleMinQty() != null;

        if (hasPrice && !hasMinQty) {
            throw new BusinessRuleException("wholesaleMinQty is required when wholesalePrice is set");
        }
        if (!hasPrice && hasMinQty) {
            throw new BusinessRuleException("wholesalePrice is required when wholesaleMinQty is set");
        }
        if (hasPrice && hasMinQty) {
            if (dto.getWholesalePrice().compareTo(dto.getPrice()) >= 0) {
                throw new BusinessRuleException("wholesalePrice must be less than regular price");
            }
        }
    }
}
