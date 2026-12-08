package com.utn.corralon.features.product.dto;

import com.utn.corralon.features.productVariant.dto.ProductVariantRequestDTO;
import com.utn.corralon.validation.StrictIntegerDeserializer;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import tools.jackson.databind.annotation.JsonDeserialize;

import java.math.BigDecimal;

/**
 * Variante que se crea junto con su producto. Mismas reglas que
 * ProductVariantRequestDTO, sin el identificador de producto (todavia no existe).
 */
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class NewVariantDTO {

    @NotBlank(message = "Attribute is required")
    @Size(max = 255, message = "Attribute must be less than 255 characters")
    private String attribute;

    @NotNull(message = "Price is required")
    @Positive(message = "Price must be positive")
    @Digits(integer = 8, fraction = 2, message = "Price must have at most 8 integer digits and 2 decimals")
    private BigDecimal price;

    @JsonDeserialize(using = StrictIntegerDeserializer.class)
    @NotNull(message = "Stock is required")
    @Min(value = 0, message = "Stock cannot be negative")
    @Max(value = ProductVariantRequestDTO.MAX_UNITS, message = "Stock cannot be greater than 1000000")
    private Integer stock;

    @Positive(message = "Wholesale price must be positive")
    @Digits(integer = 8, fraction = 2, message = "Wholesale price must have at most 8 integer digits and 2 decimals")
    private BigDecimal wholesalePrice;

    @JsonDeserialize(using = StrictIntegerDeserializer.class)
    @Min(value = 1, message = "Wholesale minimum quantity must be at least 1")
    @Max(value = ProductVariantRequestDTO.MAX_UNITS, message = "Wholesale minimum quantity cannot be greater than 1000000")
    private Integer wholesaleMinQty;

    /** Costo unitario inicial con IVA. Obligatorio para quien administra costos; nadie mas puede enviarlo. */
    @Positive(message = "El costo debe ser mayor que cero.")
    @Digits(integer = 8, fraction = 2, message = "El costo admite hasta 8 enteros y 2 decimales.")
    private BigDecimal initialCost;
}
