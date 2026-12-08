package com.utn.corralon.features.stockSettings;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/stock-settings")
@RequiredArgsConstructor
@Tag(name = "Stock settings", description = "Stock minimo general")
public class StockSettingsController {

    private final StockSettingsService service;

    @GetMapping
    @PreAuthorize("hasAuthority('STOCK_READ')")
    @Operation(summary = "Stock minimo vigente")
    public ResponseEntity<StockSettingsDTO> get() {
        return ResponseEntity.ok(new StockSettingsDTO(service.lowStockThreshold()));
    }

    @PutMapping
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    @Operation(summary = "Cambiar el stock minimo", description = "Solo administradores")
    public ResponseEntity<StockSettingsDTO> update(@Valid @RequestBody StockSettingsRequestDTO request,
                                                   Authentication authentication) {
        return ResponseEntity.ok(service.update(request.lowStockThreshold(), authentication.getName()));
    }
}
