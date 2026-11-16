package com.utn.corralon.features.stockMovement.dto;

import com.utn.corralon.features.stockMovement.enums.StockMovementType;
import com.utn.corralon.features.productVariant.dto.ProductVariantRequestDTO;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class StockMovementRequestDTO {

    @NotNull(message = "The quantity cannot be null.")
    @Min(value = -ProductVariantRequestDTO.MAX_UNITS, message = "The quantity is out of range.")
    @Max(value = ProductVariantRequestDTO.MAX_UNITS, message = "The quantity is out of range.")
    private Integer quantity;

    @NotBlank(message = "The reason cannot be blank.")
    @Size(min = 10, max = 500, message = "The reason lenth is min = 10, max = 500.")
    private String reason;

    @NotNull(message = "The variantId cannot be null.")
    private UUID variantId;
}
