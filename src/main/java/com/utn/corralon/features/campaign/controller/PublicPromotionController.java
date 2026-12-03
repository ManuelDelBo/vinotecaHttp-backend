package com.utn.corralon.features.campaign.controller;

import com.utn.corralon.features.campaign.dto.PublicCampaignDTO;
import com.utn.corralon.features.campaign.service.PublicPromotionCatalogService;
import com.utn.corralon.features.promotion.dto.PublicPromotionDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Lecturas PUBLICAS de campanas y promociones (sin sesion; GET de {@code /api/catalog/**}). Solo muestran lo vigente
 * y con descuento real. La administracion vive en {@code /api/campaigns} y {@code /api/promotions}, con permisos.
 */
@RestController
@RequestMapping("/api/catalog")
@RequiredArgsConstructor
@Tag(name = "Catalog promotions", description = "Campanas y promociones vigentes para visitantes y clientes")
public class PublicPromotionController {

    private final PublicPromotionCatalogService catalogService;

    @GetMapping("/campaigns")
    @Operation(summary = "Campanas vigentes")
    public ResponseEntity<List<PublicCampaignDTO>> campaigns() {
        return ResponseEntity.ok(catalogService.currentCampaigns());
    }

    @GetMapping("/campaigns/{slug}")
    @Operation(summary = "Detalle de una campana vigente", description = "404 si no existe o no esta vigente.")
    public ResponseEntity<PublicCampaignDTO> campaign(@PathVariable String slug) {
        return ResponseEntity.ok(catalogService.campaign(slug));
    }

    @GetMapping("/promotions")
    @Operation(summary = "Promociones independientes vigentes")
    public ResponseEntity<List<PublicPromotionDTO>> promotions() {
        return ResponseEntity.ok(catalogService.independentPromotions());
    }

    @GetMapping("/promotions/variants/{variantExternalId}")
    @Operation(summary = "Promociones aplicables a una variante")
    public ResponseEntity<List<PublicPromotionDTO>> promotionsForVariant(@PathVariable UUID variantExternalId) {
        return ResponseEntity.ok(catalogService.promotionsForVariant(variantExternalId));
    }
}
