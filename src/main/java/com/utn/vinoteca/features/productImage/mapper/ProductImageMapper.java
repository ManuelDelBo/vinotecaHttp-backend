package com.utn.vinoteca.features.productImage.mapper;

import com.utn.vinoteca.features.productImage.dto.ProductImageResponseDTO;
import com.utn.vinoteca.features.productImage.entity.ProductImageEntity;
import org.springframework.stereotype.Component;

@Component
public class ProductImageMapper {

    public ProductImageResponseDTO toResponse(ProductImageEntity image) {
        String normalizedPath = image.getImagePath() == null
                ? ""
                : image.getImagePath().replace("\\", "/");

        return ProductImageResponseDTO.builder()
                .externalId(image.getExternalId())
                .imagePath(normalizedPath)
                .url(image.getSecureUrl())
                .principal(image.isPrincipal())
                .build();
    }
}
