package com.utn.vinoteca.features.cart.dto;

import com.utn.vinoteca.features.cart_item.dto.CartItemRequestDTO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class GuestCartPreviewRequestDTO {

    @NotNull(message = "Items cannot be null")
    @Valid
    private List<CartItemRequestDTO> items;
}
