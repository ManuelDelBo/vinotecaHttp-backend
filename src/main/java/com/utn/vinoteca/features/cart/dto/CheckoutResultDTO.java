package com.utn.vinoteca.features.cart.dto;

import com.utn.vinoteca.features.order.dto.OrderResponseDTO;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class CheckoutResultDTO {
    private final OrderResponseDTO order;
    private final boolean replay;
}
