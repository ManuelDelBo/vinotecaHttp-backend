package com.utn.vinoteca.features.payment.controller;

import com.utn.vinoteca.features.payment.dto.TransferInstructionsDTO;
import com.utn.vinoteca.features.payment.dto.PaymentRequestDTO;
import com.utn.vinoteca.features.payment.dto.PaymentResponseDTO;
import com.utn.vinoteca.features.payment.service.IPaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/payments")
@RequiredArgsConstructor
@Tag(name = "Payments", description = "Endpoints para la gestion de pagos")
public class PaymentController {

    private final IPaymentService paymentService;
    private final com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAttemptResolver mercadoPagoAttempts;

    @PostMapping("/pay")
    @PreAuthorize("hasAuthority('PAYMENT_CREATE')")
    @Operation(summary = "Elegir medio de pago", description = "Registra el medio de pago de una orden. No la aprueba.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Medio de pago registrado; el pago queda pendiente"),
            @ApiResponse(responseCode = "400", description = "Medio no disponible o la orden no admite pagos")
    })
    public ResponseEntity<PaymentResponseDTO> pay(
            @Valid @RequestBody PaymentRequestDTO request,
            Authentication authentication) {

        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"));

        // Fuera de la transaccion del pago: se confirma en Mercado Pago que no queda nada por cobrar.
        if (request.getPaymentMethod() == com.utn.vinoteca.features.payment.entity.PaymentMethod.TRANSFER) {
            mercadoPagoAttempts.beforeTransfer(request.getOrderId(), authentication.getName(), isAdmin);
        }

        return ResponseEntity.ok(
                paymentService.pay(request, authentication.getName(), isAdmin)
        );
    }

    @GetMapping("/order/{orderId}")
    @PreAuthorize("hasAuthority('PAYMENT_READ')")
    @Operation(summary = "Obtener pago por orden", description = "Retorna el pago asociado a una orden")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pago encontrado"),
            @ApiResponse(responseCode = "404", description = "Pago no encontrado")
    })
    public ResponseEntity<PaymentResponseDTO> getByOrder(
            @Parameter(description = "ID externo de la orden")
            @PathVariable UUID orderId,
            Authentication authentication) {

        return ResponseEntity.ok(
                paymentService.getByOrderId(orderId, authentication.getName(), canReadAny(authentication))
        );
    }

    @GetMapping("/order/{orderId}/transfer")
    @PreAuthorize("hasAuthority('PAYMENT_READ')")
    @Operation(summary = "Datos para transferir", description = "Datos bancarios, importe y enlace de WhatsApp de una transferencia pendiente")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Datos de la transferencia"),
            @ApiResponse(responseCode = "409", description = "El pedido no tiene una transferencia pendiente")
    })
    public ResponseEntity<TransferInstructionsDTO> getTransferInstructions(
            @Parameter(description = "ID externo de la orden")
            @PathVariable UUID orderId,
            Authentication authentication) {

        return ResponseEntity.ok(
                paymentService.getTransferInstructions(orderId, authentication.getName(), canReadAny(authentication))
        );
    }

    @PostMapping("/order/{orderId}/transfer/declare")
    @PreAuthorize("hasAuthority('PAYMENT_CREATE')")
    @Operation(summary = "Informar que se hizo la transferencia", description = "El pago sigue pendiente de aprobacion")
    public ResponseEntity<PaymentResponseDTO> declareTransfer(@PathVariable UUID orderId,
                                                              Authentication authentication) {
        return ResponseEntity.ok(
                paymentService.declareTransfer(orderId, authentication.getName(), isAdmin(authentication)));
    }

    @PostMapping("/order/{orderId}/transfer/cancel")
    @PreAuthorize("hasAuthority('PAYMENT_CREATE')")
    @Operation(summary = "Dejar de pagar por transferencia", description = "No cancela el pedido")
    public ResponseEntity<PaymentResponseDTO> cancelTransfer(@PathVariable UUID orderId,
                                                             Authentication authentication) {
        return ResponseEntity.ok(
                paymentService.cancelTransfer(orderId, authentication.getName(), isAdmin(authentication)));
    }

    private boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"));
    }

    /** Quien confirma pagos tiene que poder verlos (administradores y empleados). */
    private boolean canReadAny(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN")
                        || authority.getAuthority().equals("PAYMENT_CONFIRM"));
    }
}
