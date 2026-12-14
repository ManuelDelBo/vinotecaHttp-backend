package com.utn.vinoteca.features.user.controller;

import org.springframework.data.web.PageableDefault;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.user.service.UserSummaryService;
import com.utn.vinoteca.features.user.dto.UserSummaryDTO;
import com.utn.vinoteca.features.user.service.UserPurgeService;
import com.utn.vinoteca.features.user.dto.UserPurgeResponseDTO;
import com.utn.vinoteca.features.user.dto.UserPurgeRequestDTO;
import com.utn.vinoteca.features.emailVerification.service.EmailVerificationService;
import com.utn.vinoteca.features.user.dto.ChangePasswordDTO;
import com.utn.vinoteca.features.user.dto.UserProfileUpdateDTO;
import com.utn.vinoteca.features.user.dto.UserUpdateDTO;
import com.utn.vinoteca.features.user.service.PasswordService;
import com.utn.vinoteca.features.user.dto.UserRequestDTO;
import com.utn.vinoteca.features.user.dto.UserResponseDTO;
import com.utn.vinoteca.features.user.service.IUserService;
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
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@Tag(name = "Users", description = "Endpoints para la gestion de usuarios")
public class UserController {
    private final IUserService userService;
    private final PasswordService passwordService;
    private final EmailVerificationService emailVerificationService;
    private final UserPurgeService userPurgeService;
    private final UserSummaryService userSummaryService;

    @PostMapping
    @PreAuthorize("hasAuthority('USER_CREATE')")
    @Operation(summary = "Crear usuario", description = "Crea un nuevo usuario en el sistema")
    @ApiResponse(responseCode = "201", description = "Usuario creado exitosamente")
    public ResponseEntity<UserResponseDTO> create(@RequestBody @Valid UserRequestDTO dto) {
        return ResponseEntity.status(HttpStatus.CREATED).body(userService.create(dto));
    }

    @GetMapping
    @PreAuthorize("hasAuthority('USER_LIST')")
    @Operation(summary = "Listar usuarios", description = "Retorna, paginados, los usuarios activos; role filtra por ROLE_ADMIN, ROLE_EMPLOYEE o ROLE_CUSTOMER")
    public ResponseEntity<Page<UserResponseDTO>> getAll(
            @RequestParam(required = false) Roles role,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(userService.getAll(role, pageable));
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('USER_LIST')")
    @Operation(summary = "Totales de la gestion de usuarios",
            description = "Administradores, empleados y clientes VERIFICADOS (activos). Los clientes pendientes de "
                    + "verificacion o con el enlace vencido se informan aparte y no se suman a los verificados")
    public ResponseEntity<UserSummaryDTO> summary() {
        return ResponseEntity.ok(userSummaryService.summary());
    }

    @GetMapping("/me")
    @Operation(summary = "Obtener usuario autenticado",
            description = "Retorna los datos del usuario que realizó la petición, identificado a partir del token JWT")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Usuario autenticado encontrado"),
            @ApiResponse(responseCode = "404", description = "Usuario no encontrado")
    })
    public ResponseEntity<UserResponseDTO> getMe(Authentication authentication) {
        return ResponseEntity.ok(userService.getByEmail(authentication.getName()));
    }

    @PutMapping("/me")
    @PreAuthorize("hasAuthority('ROLE_CUSTOMER')")
    @Operation(summary = "Actualizar perfil propio",
            description = "Actualiza únicamente los datos personales del usuario autenticado. No permite modificar roles, permisos, identificadores ni credenciales")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Perfil actualizado"),
            @ApiResponse(responseCode = "404", description = "Usuario no encontrado"),
            @ApiResponse(responseCode = "400", description = "Datos inválidos")
    })
    public ResponseEntity<UserResponseDTO> updateMe(
            Authentication authentication,
            @RequestBody @Valid UserProfileUpdateDTO dto) {
        return ResponseEntity.ok(userService.updateProfile(authentication.getName(), dto));
    }

    @PutMapping("/me/password")
    @Operation(summary = "Cambiar la contraseña propia",
            description = "Cambia la contraseña del usuario autenticado. Requiere la contraseña actual")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Contraseña actualizada"),
            @ApiResponse(responseCode = "400", description = "Datos inválidos"),
            @ApiResponse(responseCode = "409", description = "La contraseña actual no coincide")
    })
    public ResponseEntity<Void> changeMyPassword(
            Authentication authentication,
            @RequestBody @Valid ChangePasswordDTO dto) {
        passwordService.changePassword(authentication.getName(), dto);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/me/email-verification")
    @Operation(summary = "Reenviar la confirmacion de un cambio de correo",
            description = "Reenvia el enlace a la direccion nueva pendiente de confirmar. Limites: 60 segundos "
                    + "entre envios y 5 por hora")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Enlace reenviado"),
            @ApiResponse(responseCode = "409", description = "No hay un cambio de correo pendiente"),
            @ApiResponse(responseCode = "429", description = "Demasiados pedidos")
    })
    public ResponseEntity<Void> resendEmailChange(Authentication authentication) {
        emailVerificationService.resendEmailChange(authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{externalId}")
    @PreAuthorize("hasAuthority('USER_READ')")
    @Operation(summary = "Obtener usuario por ID", description = "Retorna un usuario por su externalId")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Usuario encontrado"),
            @ApiResponse(responseCode = "404", description = "Usuario no encontrado")
    })
    public ResponseEntity<UserResponseDTO> getByExternalId(
            @Parameter(description = "ID externo del usuario") @PathVariable UUID externalId) {
        return ResponseEntity.ok(userService.getByExternalId(externalId));
    }

    @PutMapping("/{externalId}")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    @Operation(summary = "Actualizar usuario", description = "Actualiza los datos de un usuario existente")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Usuario actualizado"),
            @ApiResponse(responseCode = "404", description = "Usuario no encontrado")
    })
    public ResponseEntity<UserResponseDTO> update(
            @Parameter(description = "ID externo del usuario") @PathVariable UUID externalId,
            @RequestBody @Valid UserUpdateDTO dto,
            Authentication authentication) {
        return ResponseEntity.ok(userService.update(externalId, dto, authentication.getName()));
    }

    @DeleteMapping("/{externalId}")
    @PreAuthorize("hasAuthority('USER_DELETE')")
    @Operation(summary = "Eliminar usuario", description = "Elimina un usuario del sistema")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Usuario eliminado"),
            @ApiResponse(responseCode = "404", description = "Usuario no encontrado")
    })
    public ResponseEntity<Void> delete(
            @Parameter(description = "ID externo del usuario") @PathVariable UUID externalId,
            Authentication authentication) {
        userService.delete(externalId, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{externalId}/permanent")
    @PreAuthorize("hasAuthority('USER_DELETE') and hasAuthority('ROLE_ADMIN')")
    @Operation(summary = "Eliminar definitivamente un cliente deshabilitado",
            description = "Solo ADMIN. Libera el correo de un cliente DESHABILITADO: sin pedidos se borra por completo; "
                    + "con pedidos se anonimiza para conservar el historial. Exige repetir el correo exacto de la cuenta")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Cuenta eliminada o anonimizada"),
            @ApiResponse(responseCode = "400", description = "El correo de confirmacion no coincide"),
            @ApiResponse(responseCode = "403", description = "No es administrador"),
            @ApiResponse(responseCode = "404", description = "Usuario no encontrado"),
            @ApiResponse(responseCode = "409", description = "Cuenta habilitada, administrativa, propia o con pedidos pendientes")
    })
    public ResponseEntity<UserPurgeResponseDTO> purge(
            @Parameter(description = "ID externo del usuario") @PathVariable UUID externalId,
            @RequestBody @Valid UserPurgeRequestDTO request,
            Authentication authentication) {
        return ResponseEntity.ok(
                userPurgeService.purge(externalId, request.getConfirmEmail(), authentication.getName()));
    }

    @GetMapping("/inactive")
    @PreAuthorize("hasAuthority('USER_LIST')")
    @Operation(summary = "Listar usuarios inactivos")
    public ResponseEntity<Page<UserResponseDTO>> getInactiveUsers(
            @RequestParam(required = false) Roles role,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(userService.getInactiveUsers(role, pageable));
    }

    @PatchMapping("/{externalId}/activate")
    @PreAuthorize("hasAuthority('USER_UPDATE')")
    @Operation(summary = "Reactivar usuario")
    public ResponseEntity<Void> activate(
            @PathVariable UUID externalId) {
        userService.activate(externalId);
        return ResponseEntity.noContent().build();
    }
}
