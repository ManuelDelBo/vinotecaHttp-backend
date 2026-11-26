package com.utn.corralon.exception;

import com.utn.corralon.features.cart.dto.CartTransferProblemDTO;

import java.util.List;

/** La transferencia del carrito de invitado no se aplico (atomica): estas lineas no se pueden pasar. */
public class CartTransferUnavailableException extends RuntimeException {

    public static final String CODE = "CART_TRANSFER_UNAVAILABLE_ITEMS";

    private final transient List<CartTransferProblemDTO> problems;

    public CartTransferUnavailableException(String message, List<CartTransferProblemDTO> problems) {
        super(message);
        this.problems = List.copyOf(problems);
    }

    public List<CartTransferProblemDTO> getProblems() {
        return problems;
    }
}
