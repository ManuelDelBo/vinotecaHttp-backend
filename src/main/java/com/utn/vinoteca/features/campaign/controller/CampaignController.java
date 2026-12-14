package com.utn.vinoteca.features.campaign.controller;

import com.utn.vinoteca.features.campaign.dto.CampaignRequestDTO;
import com.utn.vinoteca.features.campaign.dto.CampaignResponseDTO;
import com.utn.vinoteca.features.campaign.service.ICampaignService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/** Administracion de campanas. Los datos publicos salen por {@code /api/catalog/campaigns}. */
@RestController
@RequestMapping("/api/campaigns")
@RequiredArgsConstructor
@Tag(name = "Campaigns", description = "Administracion de campanas")
public class CampaignController {

    private final ICampaignService campaignService;

    @PostMapping
    @PreAuthorize("hasAuthority('CAMPAIGN_CREATE')")
    @Operation(summary = "Crear campana", description = "Se crea sin publicar. Fechas en hora de Argentina. Marcar \"enviar email al publicar\" exige el permiso CAMPAIGN_SEND_EMAIL (solo ADMIN).")
    public ResponseEntity<CampaignResponseDTO> create(@RequestBody @Valid CampaignRequestDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(campaignService.create(dto));
    }

    @PutMapping("/{externalId}")
    @PreAuthorize("hasAuthority('CAMPAIGN_UPDATE')")
    @Operation(summary = "Editar campana")
    public ResponseEntity<CampaignResponseDTO> update(@PathVariable UUID externalId,
                                                      @RequestBody @Valid CampaignRequestDTO dto) {
        return ResponseEntity.ok(campaignService.update(externalId, dto));
    }

    @GetMapping("/{externalId}")
    @PreAuthorize("hasAuthority('CAMPAIGN_READ')")
    @Operation(summary = "Ver campana")
    public ResponseEntity<CampaignResponseDTO> get(@PathVariable UUID externalId) {
        return ResponseEntity.ok(campaignService.getByExternalId(externalId));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('CAMPAIGN_LIST')")
    @Operation(summary = "Listar campanas", description = "Todas las campanas, con filtro opcional por estado activo.")
    public ResponseEntity<Page<CampaignResponseDTO>> list(
            @RequestParam(required = false) Boolean active,
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(campaignService.list(active, pageable));
    }

    @PostMapping("/{externalId}/activate")
    @PreAuthorize("hasAuthority('CAMPAIGN_ACTIVATE')")
    @Operation(summary = "Publicar campana", description = "Exige al menos una promocion asociada. Si la campana tiene marcado \"enviar email al publicar\", la campana ya esta vigente y quien publica es ADMIN, se envia un correo simple a los clientes con el correo verificado; un error de correo nunca revierte la publicacion. La respuesta informa que paso con el correo (emailOutcome).")
    public ResponseEntity<CampaignResponseDTO> activate(@PathVariable UUID externalId) {
        return ResponseEntity.ok(campaignService.activate(externalId));
    }

    @PostMapping("/{externalId}/deactivate")
    @PreAuthorize("hasAuthority('CAMPAIGN_DEACTIVATE')")
    @Operation(summary = "Despublicar campana")
    public ResponseEntity<CampaignResponseDTO> deactivate(@PathVariable UUID externalId) {
        return ResponseEntity.ok(campaignService.deactivate(externalId));
    }

    @PostMapping(value = "/{externalId}/cover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('CAMPAIGN_UPDATE')")
    @Operation(summary = "Subir portada", description = "JPG, PNG o WEBP de hasta 5 MB; reemplaza la anterior.")
    public ResponseEntity<CampaignResponseDTO> uploadCover(@PathVariable UUID externalId,
                                                           @RequestPart("file") MultipartFile file) {
        return ResponseEntity.ok(campaignService.uploadCover(externalId, file));
    }

    @DeleteMapping("/{externalId}/cover")
    @PreAuthorize("hasAuthority('CAMPAIGN_UPDATE')")
    @Operation(summary = "Quitar portada")
    public ResponseEntity<CampaignResponseDTO> removeCover(@PathVariable UUID externalId) {
        return ResponseEntity.ok(campaignService.removeCover(externalId));
    }
}
