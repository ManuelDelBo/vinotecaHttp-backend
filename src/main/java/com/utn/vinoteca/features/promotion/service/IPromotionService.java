package com.utn.vinoteca.features.promotion.service;

import com.utn.vinoteca.features.promotion.dto.AddProductVariantsRequestDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionRequestDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionResponseDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionScopeRequestDTO;
import com.utn.vinoteca.features.promotion.dto.PromotionVariantRequestDTO;
import com.utn.vinoteca.features.promotion.entity.PromotionScopeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

public interface IPromotionService {

    PromotionResponseDTO create(PromotionRequestDTO dto);

    PromotionResponseDTO update(UUID externalId, PromotionRequestDTO dto);

    PromotionResponseDTO getByExternalId(UUID externalId);

    /** @param independent true = solo sin campana; false = solo con campana; nulo = todas */
    Page<PromotionResponseDTO> list(Boolean active, UUID campaignExternalId, Boolean independent, Pageable pageable);

    PromotionResponseDTO activate(UUID externalId);

    PromotionResponseDTO deactivate(UUID externalId);

    /** Suma variantes (o actualiza el precio fijo de las que ya estan). */
    PromotionResponseDTO addVariants(UUID externalId, List<PromotionVariantRequestDTO> variants);

    PromotionResponseDTO removeVariant(UUID externalId, UUID variantExternalId);

    /** Asocia productos, categorias o marcas completos (dinamicos: lo que se cree o mueva despues entra o sale solo). */
    PromotionResponseDTO addScopes(UUID externalId, List<PromotionScopeRequestDTO> scopes);

    PromotionResponseDTO removeScope(UUID externalId, PromotionScopeType type, UUID targetExternalId);

    List<PromotionResponseDTO.Scope> getScopes(UUID externalId);

    /** Accion manual: suma las variantes ACTIVAS que el producto tiene hoy. Las futuras no se agregan solas. */
    PromotionResponseDTO addAllVariantsOfProduct(UUID externalId, UUID productExternalId, AddProductVariantsRequestDTO dto);
}
