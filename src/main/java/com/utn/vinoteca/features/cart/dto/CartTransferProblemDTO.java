package com.utn.vinoteca.features.cart.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Una linea que no se pudo transferir y por que. */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CartTransferProblemDTO {
    private UUID productVariantId;
    private String name;
    /** Nombre de CartItemAvailability, o NOT_FOUND si la variante no existe. */
    private String reason;
    /** Cantidad que quedaria en el carrito de la cuenta con esta linea (cuenta + invitado si se combina). */
    private Integer requestedQuantity;
    private Integer availableStock;
    private String message;
}
