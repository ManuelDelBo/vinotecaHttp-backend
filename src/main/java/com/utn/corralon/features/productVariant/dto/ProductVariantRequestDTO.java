package com.utn.corralon.features.productVariant.dto;

import jakarta.validation.constraints.*;
import lombok.*;

import java.math.BigDecimal;
import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class ProductVariantRequestDTO {

    // Tope de unidades por variante. Debe coincidir con MAX_UNITS del frontend
    // (src/app/shared/validation/variant-rules.ts).
    public static final long MAX_UNITS = 1_000_000;

    @NotBlank(message = "Attribute is required")
    @Size(max = 255, message = "Attribute must be less than 255 characters")
    private String attribute;

    @NotNull(message = "Price is required")
    @Positive(message = "Price must be positive")
    @Digits(integer = 8, fraction = 2, message = "Price must have at most 8 integer digits and 2 decimals")
    private BigDecimal price;

    @NotNull(message = "Stock is required")
    @Min(value = 0, message = "Stock cannot be negative")
    @Max(value = MAX_UNITS, message = "Stock cannot be greater than 1000000")
    private Integer stock;

    @Positive(message = "Wholesale price must be positive")
    @Digits(integer = 8, fraction = 2, message = "Wholesale price must have at most 8 integer digits and 2 decimals")
    private BigDecimal wholesalePrice;

    @Min(value = 1, message = "Wholesale minimum quantity must be at least 1")
    @Max(value = MAX_UNITS, message = "Wholesale minimum quantity cannot be greater than 1000000")
    private Integer wholesaleMinQty;

    @NotNull(message = "Product is required")
    private UUID productId;

}
