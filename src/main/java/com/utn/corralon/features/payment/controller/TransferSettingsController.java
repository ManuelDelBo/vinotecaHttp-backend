package com.utn.corralon.features.payment.controller;

import com.utn.corralon.features.payment.dto.TransferSettingsDTO;
import com.utn.corralon.features.payment.dto.TransferSettingsRequestDTO;
import com.utn.corralon.features.payment.service.TransferSettingsService;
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

import java.util.Map;

@RestController
@RequestMapping("/api/transfer-settings")
@RequiredArgsConstructor
@Tag(name = "Transfer settings", description = "Datos de cobro por transferencia")
public class TransferSettingsController {

    private final TransferSettingsService service;

    @GetMapping
    @PreAuthorize("hasAuthority('PAYMENT_CONFIRM')")
    @Operation(summary = "Datos de cobro vigentes", description = "Administradores y empleados")
    public ResponseEntity<TransferSettingsDTO> get() {
        return ResponseEntity.ok(service.get());
    }

    @PutMapping
    @PreAuthorize("hasAuthority('ROLE_ADMIN')")
    @Operation(summary = "Guardar los datos de cobro", description = "Solo administradores")
    public ResponseEntity<TransferSettingsDTO> update(@Valid @RequestBody TransferSettingsRequestDTO request,
                                                      Authentication authentication) {
        return ResponseEntity.ok(service.update(request, authentication.getName()));
    }

    /** Solo dice si se puede elegir transferencia: no expone la cuenta. */
    @GetMapping("/availability")
    @PreAuthorize("hasAuthority('PAYMENT_CREATE')")
    @Operation(summary = "Si la transferencia esta habilitada")
    public ResponseEntity<Map<String, Boolean>> availability() {
        return ResponseEntity.ok(Map.of("available", service.current().isPresent()));
    }
}
