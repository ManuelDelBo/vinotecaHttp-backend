package com.utn.vinoteca.features.campaign.service;

import com.utn.vinoteca.features.campaign.dto.CampaignRequestDTO;
import com.utn.vinoteca.features.campaign.dto.CampaignResponseDTO;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

public interface ICampaignService {

    CampaignResponseDTO create(CampaignRequestDTO dto);

    CampaignResponseDTO update(UUID externalId, CampaignRequestDTO dto);

    CampaignResponseDTO getByExternalId(UUID externalId);

    Page<CampaignResponseDTO> list(Boolean active, Pageable pageable);

    /**
     * Publica la campana: exige al menos una promocion asociada. Si tiene marcado «enviar email al publicar», esta vigente
     * y quien publica es ADMIN, tambien envia el correo simple (un error de correo nunca revierte la publicacion). La
     * respuesta informa que paso con el correo.
     */
    CampaignResponseDTO activate(UUID externalId);

    CampaignResponseDTO deactivate(UUID externalId);

    CampaignResponseDTO uploadCover(UUID externalId, MultipartFile file);

    CampaignResponseDTO removeCover(UUID externalId);
}
