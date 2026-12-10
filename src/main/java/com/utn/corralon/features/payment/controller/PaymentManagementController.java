package com.utn.corralon.features.payment.controller;

import com.utn.corralon.features.payment.dto.PaymentBellDTO;
import com.utn.corralon.features.payment.dto.PaymentOperationDTO;
import com.utn.corralon.features.payment.dto.PaymentPageDTO;
import com.utn.corralon.features.payment.dto.TransferRejectionDTO;
import com.utn.corralon.features.payment.service.PaymentManagementService;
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
    public com.utn.corralon.features.payment.dto.PaymentEventPageDTO events(
            @RequestParam(required = false) com.utn.corralon.features.payment.entity.ReviewDecision decision,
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
