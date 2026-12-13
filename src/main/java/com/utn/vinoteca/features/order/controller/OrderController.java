package com.utn.vinoteca.features.order.controller;

import com.utn.vinoteca.features.order.dto.OrderListingFilter;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.RequestParam;
import java.time.LocalDate;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.vinoteca.features.order.dto.OrderAdminResponseDTO;
import com.utn.vinoteca.features.order.dto.OrderResponseDTO;
import com.utn.vinoteca.features.order.dto.OrderSummaryDTO;
import com.utn.vinoteca.features.order.service.IOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
@Tag(name = "Orders", description = "Endpoints para la gestion de ordenes")
public class OrderController {

    private final IOrderService orderService;
    private final com.utn.vinoteca.features.payment.mercadopago.MercadoPagoAttemptResolver mercadoPagoAttempts;
    private final com.utn.vinoteca.features.order.receipt.OrderReceiptService receiptService;

    @GetMapping("/admin")
    @PreAuthorize("hasAuthority('ORDER_READ_ALL')")
    @Operation(summary = "Listar todas las ordenes (Admin)",
            description = "Ordenes del sistema, con busqueda por numero o cliente, rango de fechas y orden "
                    + "(newest, oldest, total_desc, total_asc). Solo admin y empleado.")
    public ResponseEntity<Page<OrderAdminResponseDTO>> getAll(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String order,
            @PageableDefault(size = 20) Pageable pageable) {

        return ResponseEntity
                .status(HttpStatus.OK)
                .body(orderService.getAll(new OrderListingFilter(search, from, to, order), pageable));
    }

    @GetMapping("/{externalId}")
    @PreAuthorize("hasAnyAuthority('ORDER_READ', 'ORDER_READ_ALL')")
    @Operation(summary = "Obtener orden por ID", description = "Retorna una orden por su externalId")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Orden encontrada"),
            @ApiResponse(responseCode = "404", description = "Orden no encontrada")
    })
    public ResponseEntity<OrderResponseDTO> getByExternalId(
            @PathVariable UUID externalId,
            Authentication authentication) {

        return ResponseEntity.ok(
                orderService.getByExternalId(externalId, authentication.getName())
        );
    }

    @GetMapping("/{externalId}/receipt")
    @PreAuthorize("hasAnyAuthority('ORDER_READ', 'ORDER_READ_ALL')")
    @Operation(summary = "Descargar comprobante de compra",
            description = "PDF interno (no es una factura) de una compra confirmada. El cliente solo accede a las propias.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Comprobante en PDF"),
            @ApiResponse(responseCode = "404", description = "Orden no encontrada"),
            @ApiResponse(responseCode = "409", description = "La compra no esta confirmada")
    })
    public ResponseEntity<byte[]> getReceipt(@PathVariable UUID externalId, Authentication authentication) {

        boolean canReadAll = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ORDER_READ_ALL".equals(authority.getAuthority()));
        var receipt = receiptService.generate(externalId, authentication.getName(), canReadAll);

        return ResponseEntity.ok()
                .contentType(org.springframework.http.MediaType.APPLICATION_PDF)
                .header(org.springframework.http.HttpHeaders.CONTENT_DISPOSITION,
                        org.springframework.http.ContentDisposition.attachment()
                                .filename(receipt.filename()).build().toString())
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(receipt.content());
    }

    @PostMapping("/{externalId}/cancel")
    @PreAuthorize("hasAnyAuthority('ORDER_CANCEL_OWN', 'ORDER_CANCEL_ANY')")
    @Operation(summary = "Cancelar orden", description = "Cancela una orden existente")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Orden cancelada"),
            @ApiResponse(responseCode = "404", description = "Orden no encontrada")
    })
    public ResponseEntity<Void> cancelOrder(
            @PathVariable UUID externalId,
            Authentication authentication,
            @org.springframework.web.bind.annotation.RequestBody(required = false) @jakarta.validation.Valid
            com.utn.vinoteca.features.order.dto.OrderCancellationDTO body
    ) {
        boolean isStaff = authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .anyMatch(authority -> authority.equals("ROLE_ADMIN") || authority.equals("ROLE_EMPLOYEE"));

        // Fuera de la transaccion de la cancelacion: se cierra en Mercado Pago lo que todavia se pueda cobrar.
        mercadoPagoAttempts.beforeCancel(externalId, authentication.getName(), isStaff);

        orderService.cancelOrder(externalId, authentication.getName(), body == null ? null : body.reason());

        return ResponseEntity.noContent().build();
    }

    @GetMapping("/user")
    @PreAuthorize("hasAuthority('ORDER_READ_BY_USER')")
    @Operation(summary = "Obtener ordenes de un usuario", description = "Retorna las órdenes del usuario que inició sesión")
    public ResponseEntity<Page<OrderSummaryDTO>> getOrdersByUser(
            Authentication authentication,
            @PageableDefault(size = 20) Pageable pageable
    ) {
        return ResponseEntity.ok(
                orderService.getOrdersByUser(authentication.getName(), pageable)
        );
    }

    @GetMapping("/user/pending")
    @PreAuthorize("hasAuthority('ORDER_READ_BY_USER')")
    @Operation(summary = "Obtener ordenes pendientes de pago del usuario",
            description = "Retorna, con su detalle, las órdenes del usuario autenticado que están pendientes de pago y dentro del plazo")
    public ResponseEntity<List<OrderResponseDTO>> getPendingOrdersByUser(
            Authentication authentication
    ) {
        return ResponseEntity.ok(
                orderService.getPendingOrdersByUser(authentication.getName())
        );
    }

    @GetMapping("/admin/{externalId}")
    @PreAuthorize("hasAuthority('ORDER_READ_ALL')")
    @Operation(summary = "Obtener orden detalle (Admin)", description = "Retorna el detalle completo de una orden. Solo admin y empleado.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Orden encontrada"),
            @ApiResponse(responseCode = "404", description = "Orden no encontrada")
    })
    public ResponseEntity<OrderAdminResponseDTO> getAdminOrder(
            @Parameter(description = "ID externo de la orden") @PathVariable UUID externalId) {

        return ResponseEntity.ok(orderService.getAdminOrder(externalId));
    }
    @GetMapping("/admin/user/{userExternalId}")
    @PreAuthorize("hasAuthority('ORDER_READ_ALL')")
    public ResponseEntity<Page<OrderSummaryDTO>> getOrdersByUser(
            @PathVariable UUID userExternalId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) String order,
            @PageableDefault(size = 20) Pageable pageable) {

        return ResponseEntity.ok(orderService.getOrdersByUserId(
                userExternalId, new OrderListingFilter(search, from, to, order), pageable));
    }
}
