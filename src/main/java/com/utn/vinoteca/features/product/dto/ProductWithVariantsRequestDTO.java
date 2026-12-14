package com.utn.vinoteca.features.product.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

/** Alta de un producto junto con sus variantes, en una sola operacion. */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ProductWithVariantsRequestDTO {

    @Valid
    @NotNull(message = "Product is required")
    private ProductRequestDTO product;

    @Valid
    @NotEmpty(message = "At least one variant is required")
    private List<NewVariantDTO> variants;
}
