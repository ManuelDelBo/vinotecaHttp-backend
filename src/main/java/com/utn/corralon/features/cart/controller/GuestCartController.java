package com.utn.corralon.features.cart.controller;

import com.utn.corralon.features.cart.dto.CartMergeRequestDTO;
import com.utn.corralon.features.cart.dto.CartMergeResultDTO;
import com.utn.corralon.features.cart.dto.GuestCartPreviewRequestDTO;
import com.utn.corralon.features.cart.dto.GuestCartPreviewResponseDTO;
import com.utn.corralon.features.cart.service.GuestCartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/carts")
@Tag(name = "Cart (invitado)", description = "Vista previa publica del carrito de invitado y su transferencia a la cuenta")
public class GuestCartController {

    private final GuestCartService guestCartService;

    public GuestCartController(GuestCartService guestCartService) {
        this.guestCartService = guestCartService;
    }

    @PostMapping("/guest/preview")
    @Operation(summary = "Vista previa del carrito de invitado (publico)",
            description = "Calcula precios y disponibilidad actuales de las lineas enviadas. Solo consulta: no guarda nada.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Carrito calculado"),
            @ApiResponse(responseCode = "400", description = "Mas de 50 lineas, cantidades fuera de rango o variantes repetidas")
    })
    public ResponseEntity<GuestCartPreviewResponseDTO> preview(@Valid @RequestBody GuestCartPreviewRequestDTO request) {
        return ResponseEntity.ok(guestCartService.preview(request));
    }

    @PostMapping("/merge")
    @PreAuthorize("hasAuthority('CART_CREATE_OR_UPDATE') and !hasAnyAuthority('ROLE_ADMIN', 'ROLE_EMPLOYEE')")
    @Operation(summary = "Transferir el carrito de invitado a la cuenta",
            description = "Idempotente por transferId: el mismo transferId con el mismo contenido no vuelve a sumar; "
                    + "con otro contenido responde 409. Atomico salvo que se autorice onUnavailable=SKIP.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Transferencia aplicada (o ya aplicada antes)"),
            @ApiResponse(responseCode = "400", description = "Solicitud invalida"),
            @ApiResponse(responseCode = "409", description = "Lineas no transferibles o transferId reutilizado con otro contenido")
    })
    public ResponseEntity<CartMergeResultDTO> merge(@Valid @RequestBody CartMergeRequestDTO request,
                                                    Authentication authentication) {
        return ResponseEntity.ok(guestCartService.merge(authentication.getName(), request));
    }
}
