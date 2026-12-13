package com.utn.vinoteca.features.catalog.controller;

import org.springframework.data.web.PageableDefault;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.vinoteca.features.product.specification.ProductListingFilter;
import java.math.BigDecimal;
import com.utn.vinoteca.features.brand.service.IBrandService;
import com.utn.vinoteca.features.catalog.dto.CatalogOptionDTO;
import com.utn.vinoteca.features.category.service.ICategoryService;
import com.utn.vinoteca.features.product.dto.ProductResponseDTO;
import com.utn.vinoteca.features.product.service.IProductService;
import com.utn.vinoteca.features.productVariant.dto.ProductVariantResponseDTO;
import com.utn.vinoteca.features.productVariant.service.IProductVariantService;
import com.utn.vinoteca.features.supplier.service.ISupplierService;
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
    private final com.utn.vinoteca.features.catalog.service.BestSellerService bestSellerService;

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
                    + "los que no, al final e identificados con available=false. Paginado")
    public ResponseEntity<Page<ProductResponseDTO>> getProducts(
            @Parameter(description = "Nombre del producto (busqueda parcial)") @RequestParam(required = false) String name,
            @Parameter(description = "IDs de proveedor") @RequestParam(required = false) List<UUID> supplierId,
            @Parameter(description = "IDs de categoria") @RequestParam(required = false) List<UUID> categoryId,
            @Parameter(description = "IDs de marca") @RequestParam(required = false) List<UUID> brandId,
            @Parameter(description = "Solo estos productos") @RequestParam(required = false) List<UUID> ids,
            @Parameter(description = "Precio \"desde\" minimo") @RequestParam(required = false) BigDecimal minPrice,
            @Parameter(description = "Precio \"desde\" maximo") @RequestParam(required = false) BigDecimal maxPrice,
            @Parameter(description = "Solo productos con stock") @RequestParam(defaultValue = "false") boolean inStock,
            @Parameter(description = "price-asc, price-desc, name-asc, name-desc") @RequestParam(required = false) String order,
            @PageableDefault(size = 12) Pageable pageable) {
        return ResponseEntity.ok(productService.searchCatalog(new ProductListingFilter(
                name, categoryId, brandId, supplierId, ids, minPrice, maxPrice, inStock, order), pageable));
    }

    @GetMapping("/products/best-sellers")
    @Operation(summary = "Productos mas vendidos",
            description = "Productos a la venta ordenados por unidades vendidas (pagos aprobados). Sin cifras de venta")
    public ResponseEntity<List<ProductResponseDTO>> getBestSellers(@RequestParam(defaultValue = "12") int limit) {
        return ResponseEntity.ok(bestSellerService.bestSellers(limit));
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
