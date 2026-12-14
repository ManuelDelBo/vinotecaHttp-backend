package com.utn.vinoteca.features.cart_item.dto;

import com.utn.vinoteca.validation.StrictIntegerDeserializer;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import tools.jackson.databind.annotation.JsonDeserialize;

@Data
@AllArgsConstructor
@NoArgsConstructor
public class CartItemQuantityUpdateDTO {
    // Solo enteros: 2.5 o "3" se rechazan con 400 en lugar de convertirse.
    @JsonDeserialize(using = StrictIntegerDeserializer.class)
    @NotNull(message = "Quantity cannot be null.")
    @Min(value = 1, message = "Quantity must be at least 1.")
    private Integer quantity;
}
