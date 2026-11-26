package com.utn.corralon.features.cart.dto;

import com.utn.corralon.features.cart_item.dto.CartItemRequestDTO;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CartMergeRequestDTO {

    /** UUID generado por el cliente para cada intento de transferencia (clave de idempotencia). */
    @NotBlank(message = "transferId is required")
    private String transferId;

    @NotNull(message = "strategy is required")
    private CartTransferStrategy strategy;

    /** Opcional: si falta, se usa FAIL (atomico). */
    private UnavailablePolicy onUnavailable;

    @NotNull(message = "Items cannot be null")
    @Valid
    private List<CartItemRequestDTO> items;
}
