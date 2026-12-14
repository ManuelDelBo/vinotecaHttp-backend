package com.utn.vinoteca.features.payment.controller;

import com.utn.vinoteca.features.payment.dto.PaymentBellDTO;
import com.utn.vinoteca.features.payment.dto.PaymentOperationDTO;
import com.utn.vinoteca.features.payment.dto.PaymentPageDTO;
import com.utn.vinoteca.features.payment.dto.TransferRejectionDTO;
import com.utn.vinoteca.features.payment.service.PaymentManagementService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/payment-management")
@PreAuthorize("hasAuthority('PAYMENT_CONFIRM')")
@RequiredArgsConstructor
@Tag(name = "Payment management", description = "Revision de transferencias y avisos internos")
public class PaymentManagementController {

    private final PaymentManagementService service;
    private final com.utn.vinoteca.features.payment.mercadopago.MercadoPagoCaseService cases;

    private final com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAlertService alerts;

    /** Alertas de pago propias, primero las pendientes. Se marcan como leidas con el endpoint de la campanita. */
    @GetMapping("/alerts")
    public com.utn.vinoteca.features.payment.dto.PaymentAlertPageDTO alerts(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            Authentication authentication) {
        return alerts.page(authentication.getName(), page, size);
    }

    /** Vuelve a consultar a Mercado Pago los pagos de un pedido. */
    @PostMapping("/orders/{orderId}/mercadopago/verify")
    public ResponseEntity<Void> verifyMercadoPago(@PathVariable UUID orderId) {
        cases.verifyOrder(orderId);
        return ResponseEntity.noContent().build();
    }

    /** Cobros de Mercado Pago que no se pudieron aplicar solos y esperan una decision. */
    @GetMapping("/mercadopago-cases")
    public java.util.List<com.utn.vinoteca.features.payment.dto.MercadoPagoCaseDTO> mercadoPagoCases() {
        return cases.open();
    }

    /** Vuelve a consultar a Mercado Pago: si el dinero ya se devolvio, el caso se cierra. */
    @PostMapping("/mercadopago-cases/{mpPaymentId}/verify")
    public ResponseEntity<Void> verifyCase(@PathVariable String mpPaymentId) {
        cases.verify(mpPaymentId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/mercadopago-cases/{mpPaymentId}/accept")
    public ResponseEntity<Void> acceptCase(@PathVariable String mpPaymentId, Authentication authentication) {
        cases.accept(mpPaymentId, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/bell")
    public PaymentBellDTO bell(Authentication authentication) {
        return service.bell(authentication.getName());
    }

    @PostMapping("/bell/{notificationId}/read")
    public ResponseEntity<Void> markRead(@PathVariable UUID notificationId, Authentication authentication) {
        service.markRead(notificationId, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/bell/read-all")
    public ResponseEntity<Void> markAllRead(Authentication authentication) {
        service.markAllRead(authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/pending")
    public PaymentPageDTO pending(@RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        return service.pending(page, size);
    }

    @GetMapping("/history")
    public PaymentPageDTO history(@RequestParam(required = false) String state,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        return service.history(state, page, size);
    }

    @GetMapping("/events")
    public com.utn.vinoteca.features.payment.dto.PaymentEventPageDTO events(
            @RequestParam(required = false) com.utn.vinoteca.features.payment.entity.ReviewDecision decision,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return service.events(decision, page, size);
    }

    @GetMapping("/orders/{orderId}")
    public PaymentOperationDTO detail(@PathVariable UUID orderId) {
        return service.detail(orderId);
    }

    @PostMapping("/orders/{orderId}/confirm")
    public PaymentOperationDTO confirm(@PathVariable UUID orderId, Authentication authentication) {
        return service.confirm(orderId, authentication.getName());
    }

    @PostMapping("/orders/{orderId}/reject")
    public PaymentOperationDTO reject(@PathVariable UUID orderId, @RequestBody @Valid TransferRejectionDTO body,
                                      Authentication authentication) {
        return service.reject(orderId, body.reason(), authentication.getName());
    }
}
