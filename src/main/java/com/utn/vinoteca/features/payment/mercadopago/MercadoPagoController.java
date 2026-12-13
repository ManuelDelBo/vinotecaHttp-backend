package com.utn.vinoteca.features.payment.mercadopago;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
@Tag(name = "Mercado Pago", description = "Checkout Pro con Orders API (Sandbox)")
public class MercadoPagoController {

    private final MercadoPagoCheckoutService checkoutService;
    private final MercadoPagoAttemptResolver resolver;

    /** Sin cuerpo: importe, moneda y referencia salen del pedido. Solo el dueño, tampoco el administrador. */
    @PostMapping("/order/{orderId}/mercadopago/checkout")
    @PreAuthorize("hasAuthority('PAYMENT_CREATE')")
    @Operation(summary = "Iniciar Checkout Pro", description = "Devuelve el enlace de pago. No aprueba nada.")
    public MercadoPagoCheckoutDTO checkout(@PathVariable UUID orderId, Authentication authentication) {
        return checkoutService.checkout(orderId, authentication.getName());
    }

    /** Mientras el cliente espera: trae de Mercado Pago lo que haya cambiado. Solo el dueño; no recibe datos del pago. */
    @PostMapping("/order/{orderId}/mercadopago/sync")
    @PreAuthorize("hasAuthority('PAYMENT_CREATE')")
    @Operation(summary = "Actualizar el estado del pago", description = "Consulta a Mercado Pago. El estado se lee del pedido.")
    public MercadoPagoSyncDTO sync(@PathVariable UUID orderId, Authentication authentication) {
        return new MercadoPagoSyncDTO(resolver.refresh(orderId, authentication.getName()));
    }
}
