package com.utn.vinoteca.features.cart.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CartMergeResultDTO {
    /** Carrito de la cuenta despues de la transferencia. */
    private CartResponseDTO cart;
    private int transferredLines;
    private int skippedLines;
    /** Lineas omitidas (solo con SKIP). Vacio si la respuesta repite una transferencia ya aplicada. */
    private List<CartTransferProblemDTO> skipped;
    /** true si el transferId ya estaba aplicado: no se volvio a sumar nada. */
    private boolean replayed;
}
