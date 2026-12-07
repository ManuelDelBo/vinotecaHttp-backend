package com.utn.corralon.features.product.controller;


import org.springframework.data.web.PageableDefault;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.corralon.features.product.specification.ProductListingFilter;
import com.utn.corralon.features.product.dto.ProductDeleteResponseDTO;
import com.utn.corralon.features.product.dto.ProductRequestDTO;
import com.utn.corralon.features.product.dto.ProductResponseDTO;
import com.utn.corralon.features.product.dto.ProductWithVariantsRequestDTO;
import com.utn.corralon.features.product.service.IProductService;
import com.utn.corralon.features.product.service.ProductCreationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;
@AllArgsConstructor

@RestController
@RequestMapping("/api/products")
@Tag(name = "Products", description = "Endpoints para la gestion de productos")
public class ProductController {
    private final IProductService productService;
    private final ProductCreationService productCreationService;

    @GetMapping("/{externalId}")
    @Operation(summary = "Obtener producto por ID", description = "Retorna un producto activo por su externalId")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Producto encontrado"),
            @ApiResponse(responseCode = "404", description = "Producto no encontrado")
    })
    public ResponseEntity<ProductResponseDTO> getById(
            @Parameter(description = "ID externo del producto") @PathVariable UUID externalId) {
        return  ResponseEntity
                .status(HttpStatus.OK)
                .body(productService.getById(externalId));
    }

    @PreAuthorize("hasAuthority('PRODUCT_CREATE')")
    @PostMapping
    @Operation(summary = "Crear producto", description = "Crea un nuevo producto en el sistema")
    @ApiResponse(responseCode = "201", description = "Producto creado exitosamente")
    public ResponseEntity<ProductResponseDTO> create(
            @Valid
            @RequestBody ProductRequestDTO productRequestDTO) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(productService.create(productRequestDTO));
    }

    @PreAuthorize("hasAuthority('PRODUCT_CREATE') and hasAuthority('PRODUCT_VARIANT_CREATE')")
    @PostMapping("/with-variants")
    @Operation(summary = "Crear producto con variantes",
            description = "Crea el producto y sus variantes en una sola transaccion: si algo falla, no se crea nada")
    @ApiResponse(responseCode = "201", description = "Producto y variantes creados")
    public ResponseEntity<ProductResponseDTO> createWithVariants(
            @Valid
            @RequestBody ProductWithVariantsRequestDTO request,
            Authentication authentication) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(productCreationService.createWithVariants(
                        request,
                        authentication != null ? authentication.getName() : null));
    }

    @PreAuthorize("hasAuthority('PRODUCT_UPDATE')")
    @PutMapping("/{externalId}")
    @Operation(summary = "Actualizar producto", description = "Actualiza los datos de un producto existente")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Producto actualizado"),
            @ApiResponse(responseCode = "404", description = "Producto no encontrado")
    })
    public ResponseEntity<ProductResponseDTO> update(
            @Parameter(description = "ID externo del producto") @PathVariable UUID externalId,
            @Valid
            @RequestBody ProductRequestDTO productRequestDTO) {
        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(productService.update(externalId, productRequestDTO)
        );
    }

    @PreAuthorize("hasAuthority('PRODUCT_DELETE')")
    @DeleteMapping("/{externalId}")
    @Operation(summary = "Eliminar producto", description = "Eliminacion logica de un producto")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Producto eliminado"),
            @ApiResponse(responseCode = "404", description = "Producto no encontrado")
    })
    public ResponseEntity<ProductDeleteResponseDTO> delete(
            @Parameter(description = "ID externo del producto") @PathVariable UUID externalId) {
        return ResponseEntity
                .status(HttpStatus.OK)
                .body(productService.delete(externalId));
    }

    @PreAuthorize("hasAuthority('PRODUCT_ACTIVATE')")
    @PatchMapping("/{externalId}/activate")
    @Operation(summary = "Activar producto", description = "Activa un producto previamente desactivado")
    @ApiResponse(responseCode = "204", description = "Producto activado")
    public ResponseEntity<Void> activate(
            @Parameter(description = "ID externo del producto") @PathVariable UUID externalId,
            @Parameter(description = "Reactivar tambien las variantes inactivas del producto")
            @RequestParam(defaultValue = "false") boolean activateVariants) {
        productService.activate(externalId, activateVariants);
        return ResponseEntity
                .status(HttpStatus.NO_CONTENT)
                .build();
    }

    @PreAuthorize("hasAuthority('PRODUCT_LIST_INACTIVE')")
    @GetMapping("/inactive/{externalId}")
    @Operation(summary = "Obtener producto inactivo por ID", description = "Retorna un producto inactivo por su externalId. Solo para gestion")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Producto encontrado"),
            @ApiResponse(responseCode = "404", description = "Producto no encontrado")
    })
    public ResponseEntity<ProductResponseDTO> getInactiveById(
            @Parameter(description = "ID externo del producto") @PathVariable UUID externalId) {
        return ResponseEntity
                .status(HttpStatus.OK)
                .body(productService.getInactiveByExternalId(externalId));
    }

    @GetMapping("/search")
    @Operation(summary = "Buscar productos activos", description = "Busca productos activos con filtros opcionales")
    public ResponseEntity<Page<ProductResponseDTO>> search(
            @Parameter(description = "Nombre del producto") @RequestParam(required = false) String name,
            @Parameter(description = "IDs de proveedor") @RequestParam(required = false) List<UUID> supplierId,
            @Parameter(description = "IDs de categoria") @RequestParam(required = false) List<UUID> categoryId,
            @Parameter(description = "IDs de marca") @RequestParam(required = false) List<UUID> brandId,
            @Parameter(description = "price-asc, price-desc, name-asc, name-desc") @RequestParam(required = false) String order,
            @PageableDefault(size = 12) Pageable pageable) {

        return ResponseEntity.ok(productService.search(
                new ProductListingFilter(name, categoryId, brandId, supplierId, null, null, null, false, order), pageable));
    }

    @PreAuthorize("hasAuthority('PRODUCT_LIST_INACTIVE')")
    @GetMapping("/inactive")
    @Operation(summary = "Buscar productos inactivos", description = "Busca productos inactivos con filtros opcionales")
    public ResponseEntity<Page<ProductResponseDTO>> getInactive(
            @Parameter(description = "Nombre del producto") @RequestParam(required = false) String name,
            @Parameter(description = "IDs de proveedor") @RequestParam(required = false) List<UUID> supplierId,
            @Parameter(description = "IDs de categoria") @RequestParam(required = false) List<UUID> categoryId,
            @Parameter(description = "IDs de marca") @RequestParam(required = false) List<UUID> brandId,
            @Parameter(description = "price-asc, price-desc, name-asc, name-desc") @RequestParam(required = false) String order,
            @PageableDefault(size = 12) Pageable pageable) {

        return ResponseEntity.ok(productService.getInactive(
                new ProductListingFilter(name, categoryId, brandId, supplierId, null, null, null, false, order), pageable));
    }

}
