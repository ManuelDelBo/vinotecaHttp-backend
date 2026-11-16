package com.utn.corralon.features.catalog.controller;

import com.utn.corralon.features.brand.service.IBrandService;
import com.utn.corralon.features.catalog.dto.CatalogOptionDTO;
import com.utn.corralon.features.category.service.ICategoryService;
import com.utn.corralon.features.product.dto.ProductResponseDTO;
import com.utn.corralon.features.product.service.IProductService;
import com.utn.corralon.features.productVariant.dto.ProductVariantResponseDTO;
import com.utn.corralon.features.productVariant.service.IProductVariantService;
import com.utn.corralon.features.supplier.service.ISupplierService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Lecturas publicas del catalogo, disponibles tambien para visitantes sin
 * sesion. Solo exponen elementos activos y los datos necesarios para
 * navegar y filtrar. La gestion (altas, bajas, inactivos) sigue en los
 * controladores de cada entidad, con sus permisos.
 */
@RestController
@RequestMapping("/api/catalog")
@RequiredArgsConstructor
@Tag(name = "Catalog", description = "Lecturas publicas del catalogo para visitantes y clientes")
public class CatalogController {

    private final ICategoryService categoryService;
    private final IBrandService brandService;
    private final ISupplierService supplierService;
    private final IProductService productService;
    private final IProductVariantService productVariantService;

    @GetMapping("/categories")
    @Operation(summary = "Categorias activas", description = "Opciones de filtro por categoria")
    public ResponseEntity<List<CatalogOptionDTO>> getCategories() {
        return ResponseEntity.ok(categoryService.getAll().stream()
                .map(category -> new CatalogOptionDTO(category.getExternalId(), category.getName()))
                .toList());
    }

    @GetMapping("/brands")
    @Operation(summary = "Marcas activas", description = "Opciones de filtro por marca")
    public ResponseEntity<List<CatalogOptionDTO>> getBrands() {
        return ResponseEntity.ok(brandService.getAll().stream()
                .map(brand -> new CatalogOptionDTO(brand.getExternalId(), brand.getName()))
                .toList());
    }

    @GetMapping("/suppliers")
    @Operation(summary = "Proveedores activos",
            description = "Opciones de filtro por proveedor. Solo identificador y nombre")
    public ResponseEntity<List<CatalogOptionDTO>> getSuppliers() {
        return ResponseEntity.ok(supplierService.getAll().stream()
                .map(supplier -> new CatalogOptionDTO(supplier.getExternalId(), supplier.getName()))
                .toList());
    }

    @GetMapping("/products")
    @Operation(summary = "Productos del catalogo",
            description = "Productos activos con al menos una variante activa. Primero los que tienen stock; "
                    + "los que no, al final e identificados con available=false")
    public ResponseEntity<List<ProductResponseDTO>> getProducts(
            @Parameter(description = "Nombre del producto (busqueda parcial)") @RequestParam(required = false) String name,
            @Parameter(description = "ID del proveedor") @RequestParam(required = false) UUID supplierId,
            @Parameter(description = "ID de la categoria") @RequestParam(required = false) UUID categoryId,
            @Parameter(description = "ID de la marca") @RequestParam(required = false) UUID brandId) {
        return ResponseEntity.ok(productService.searchCatalog(name, supplierId, categoryId, brandId));
    }

    @GetMapping("/products/{productId}/variants")
    @Operation(summary = "Variantes activas de un producto",
            description = "Retorna las variantes activas de un producto activo, con su precio y stock")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Variantes del producto"),
            @ApiResponse(responseCode = "404", description = "Producto no encontrado o inactivo")
    })
    public ResponseEntity<List<ProductVariantResponseDTO>> getProductVariants(
            @Parameter(description = "ID externo del producto") @PathVariable UUID productId) {

        // Responde 404 si el producto no existe o esta inactivo.
        productService.getById(productId);

        return ResponseEntity.ok(productVariantService.search(
                null, null, null, null, productId, null, null, null));
    }
}
