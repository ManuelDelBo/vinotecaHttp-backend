package com.utn.vinoteca.features.promotion.controller;

import com.utn.vinoteca.features.promotion.dto.AddProductVariantsRequestDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionRequestDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionResponseDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionScopesRequestDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionVariantsRequestDTO;
import com.utn.vinoteca.features.promotion.entity.PromotionScopeType;
import com.utn.vinoteca.features.promotion.service.IPromotionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Administracion de promociones. Los datos publicos salen por {@code /api/catalog/promotions}. */
@RestController
@RequestMapping("/api/promotions")
@RequiredArgsConstructor
@Tag(name = "Promotions", description = "Administracion de promociones")
public class PromotionController {

    private final IPromotionService promotionService;

    @PostMapping
    @PreAuthorize("hasAuthority('PROMOTION_CREATE')")
    @Operation(summary = "Crear promocion",
            description = "Se crea inactiva, con o sin campana. Fechas en hora de Argentina.")
    public ResponseEntity<PromotionResponseDTO> create(@RequestBody @Valid PromotionRequestDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(promotionService.create(dto));
    }

    @PutMapping("/{externalId}")
    @PreAuthorize("hasAuthority('PROMOTION_UPDATE')")
    @Operation(summary = "Editar promocion", description = "No modifica las variantes: tienen sus propios endpoints.")
    public ResponseEntity<PromotionResponseDTO> update(@PathVariable UUID externalId,
                                                       @RequestBody @Valid PromotionRequestDTO dto) {
        return ResponseEntity.ok(promotionService.update(externalId, dto));
    }

    @GetMapping("/{externalId}")
    @PreAuthorize("hasAuthority('PROMOTION_READ')")
    @Operation(summary = "Ver promocion")
    public ResponseEntity<PromotionResponseDTO> get(@PathVariable UUID externalId) {
        return ResponseEntity.ok(promotionService.getByExternalId(externalId));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PROMOTION_LIST')")
    @Operation(summary = "Listar promociones",
            description = "Filtros opcionales: active, campaignId y independent (true = sin campana).")
    public ResponseEntity<Page<PromotionResponseDTO>> list(
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) UUID campaignId,
            @RequestParam(required = false) Boolean independent,
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(promotionService.list(active, campaignId, independent, pageable));
    }

    @PostMapping("/{externalId}/activate")
    @PreAuthorize("hasAuthority('PROMOTION_ACTIVATE')")
    @Operation(summary = "Activar promocion", description = "Exige al menos una variante y, en precio fijo, un precio en cada una.")
    public ResponseEntity<PromotionResponseDTO> activate(@PathVariable UUID externalId) {
        return ResponseEntity.ok(promotionService.activate(externalId));
    }

    @PostMapping("/{externalId}/deactivate")
    @PreAuthorize("hasAuthority('PROMOTION_DEACTIVATE')")
    @Operation(summary = "Desactivar promocion")
    public ResponseEntity<PromotionResponseDTO> deactivate(@PathVariable UUID externalId) {
        return ResponseEntity.ok(promotionService.deactivate(externalId));
    }

    @PostMapping("/{externalId}/variants")
    @PreAuthorize("hasAuthority('PROMOTION_MANAGE_SCOPE')")
    @Operation(summary = "Agregar variantes", description = "Solo variantes activas de productos activos.")
    public ResponseEntity<PromotionResponseDTO> addVariants(@PathVariable UUID externalId,
                                                            @RequestBody @Valid PromotionVariantsRequestDTO dto) {
        return ResponseEntity.ok(promotionService.addVariants(externalId, dto.variants()));
    }

    @DeleteMapping("/{externalId}/variants/{variantExternalId}")
    @PreAuthorize("hasAuthority('PROMOTION_MANAGE_SCOPE')")
    @Operation(summary = "Quitar una variante")
    public ResponseEntity<PromotionResponseDTO> removeVariant(@PathVariable UUID externalId,
                                                              @PathVariable UUID variantExternalId) {
        return ResponseEntity.ok(promotionService.removeVariant(externalId, variantExternalId));
    }

    @GetMapping("/{externalId}/scopes")
    @PreAuthorize("hasAuthority('PROMOTION_READ')")
    @Operation(summary = "Consultar los alcances dinamicos (productos, categorias y marcas completos)")
    public ResponseEntity<List<PromotionResponseDTO.Scope>> scopes(@PathVariable UUID externalId) {
        return ResponseEntity.ok(promotionService.getScopes(externalId));
    }

    @PostMapping("/{externalId}/scopes")
    @PreAuthorize("hasAuthority('PROMOTION_MANAGE_SCOPE')")
    @Operation(summary = "Asociar productos, categorias o marcas completos",
            description = "Dinamico: los productos y variantes creados despues (o movidos de categoria o marca) entran "
                    + "o salen solos. No admite precio fijo.")
    public ResponseEntity<PromotionResponseDTO> addScopes(@PathVariable UUID externalId,
                                                          @RequestBody @Valid PromotionScopesRequestDTO dto) {
        return ResponseEntity.ok(promotionService.addScopes(externalId, dto.scopes()));
    }

    @DeleteMapping("/{externalId}/scopes/{type}/{targetExternalId}")
    @PreAuthorize("hasAuthority('PROMOTION_MANAGE_SCOPE')")
    @Operation(summary = "Quitar un producto, categoria o marca completos")
    public ResponseEntity<PromotionResponseDTO> removeScope(@PathVariable UUID externalId,
                                                            @PathVariable PromotionScopeType type,
                                                            @PathVariable UUID targetExternalId) {
        return ResponseEntity.ok(promotionService.removeScope(externalId, type, targetExternalId));
    }

    @PostMapping("/{externalId}/variants/products/{productExternalId}")
    @PreAuthorize("hasAuthority('PROMOTION_MANAGE_SCOPE')")
    @Operation(summary = "Agregar todas las variantes actuales de un producto",
            description = "Accion manual: las variantes que el producto cree despues no se agregan solas.")
    public ResponseEntity<PromotionResponseDTO> addAllVariantsOfProduct(
            @PathVariable UUID externalId,
            @PathVariable UUID productExternalId,
            @RequestBody(required = false) AddProductVariantsRequestDTO dto) {
        return ResponseEntity.ok(promotionService.addAllVariantsOfProduct(externalId, productExternalId, dto));
    }
}
