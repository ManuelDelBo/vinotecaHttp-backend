package com.utn.corralon.features.notifications.controller;

import org.springframework.security.core.Authentication;
import com.utn.corralon.features.notifications.dto.NotificationRequestDTO;
import com.utn.corralon.features.notifications.dto.NotificationResponseDTO;
import com.utn.corralon.features.notifications.service.INotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
@Tag(name = "Notifications", description = "Endpoints para la gestion de notificaciones")
public class NotificationController {

    private final INotificationService notificationService;

    @PostMapping
    @PreAuthorize("hasAuthority('NOTIFICATION_CREATE')")
    @Operation(summary = "Crear notificacion", description = "Crea una nueva notificacion")
    @ApiResponse(responseCode = "201", description = "Notificacion creada exitosamente")
    public ResponseEntity<NotificationResponseDTO> create(@RequestBody @Valid NotificationRequestDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(notificationService.create(dto));
    }

    @GetMapping("/mine")
    @PreAuthorize("hasAuthority('ROLE_CUSTOMER') and hasAuthority('NOTIFICATION_READ_BY_USER')")
    @Operation(summary = "Mis notificaciones", description = "Avisos del cliente autenticado, del mas nuevo al mas viejo")
    public ResponseEntity<com.utn.corralon.features.notifications.dto.CustomerNotificationPageDTO> getMine(
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "0") int page,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "20") int size,
            Authentication authentication) {
        return ResponseEntity.ok(notificationService.getMine(authentication.getName(), page, size));
    }

    @PatchMapping("/mine/read-all")
    @PreAuthorize("hasAuthority('ROLE_CUSTOMER') and hasAuthority('NOTIFICATION_MARK_ALL_AS_READ')")
    @Operation(summary = "Marcar mis notificaciones como leidas")
    public ResponseEntity<Void> markMineAsRead(Authentication authentication) {
        notificationService.markMineAsRead(authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/user/{userId}")
    @PreAuthorize("hasAuthority('NOTIFICATION_READ_BY_USER')")
    @Operation(summary = "Obtener notificaciones de usuario", description = "Retorna todas las notificaciones de un usuario")
    public ResponseEntity<List<NotificationResponseDTO>> getAllByUserId(
            @Parameter(description = "ID externo del usuario") @PathVariable UUID userId,
            Authentication authentication) {
        return ResponseEntity.ok(notificationService.getAllByUserId(userId, authentication.getName()));
    }

    @PatchMapping("/{notificationExternalId}/read")
    @PreAuthorize("hasAuthority('NOTIFICATION_MARK_AS_READ')")
    @Operation(summary = "Marcar notificacion como leida", description = "Marca una notificacion especifica como leida")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Notificacion marcada como leida"),
            @ApiResponse(responseCode = "404", description = "Notificacion no encontrada")
    })
    public ResponseEntity<NotificationResponseDTO> markAsRead(
            @Parameter(description = "ID externo de la notificacion") @PathVariable UUID notificationExternalId,
            Authentication authentication) {
        return ResponseEntity.ok(notificationService.markAsRead(notificationExternalId, authentication.getName()));
    }

    @DeleteMapping("/{notificationExternalId}")
    @PreAuthorize("hasAuthority('NOTIFICATION_DELETE')")
    @Operation(summary = "Eliminar notificacion", description = "Elimina una notificacion propia que no sea un aviso de compra")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Notificacion eliminada"),
            @ApiResponse(responseCode = "404", description = "Notificacion no encontrada")
    })
    public ResponseEntity<Void> delete(
            @Parameter(description = "ID externo de la notificacion") @PathVariable UUID notificationExternalId,
            Authentication authentication) {
        notificationService.delete(notificationExternalId, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/user/{userId}/read-all")
    @PreAuthorize("hasAuthority('NOTIFICATION_MARK_ALL_AS_READ')")
    @Operation(summary = "Marcar todas como leidas", description = "Marca todas las notificaciones de un usuario como leidas")
    @ApiResponse(responseCode = "204", description = "Todas las notificaciones marcadas como leidas")
    public ResponseEntity<Void> markAllAsReadByUserId(
            @Parameter(description = "ID externo del usuario") @PathVariable UUID userId,
            Authentication authentication) {
        notificationService.markAllAsReadByUserId(userId, authentication.getName());
        return ResponseEntity.noContent().build();
    }
}
