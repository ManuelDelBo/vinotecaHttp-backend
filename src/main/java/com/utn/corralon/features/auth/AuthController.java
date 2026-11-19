package com.utn.corralon.features.auth;

import com.utn.corralon.features.user.dto.UserResponseDTO;
import com.utn.corralon.features.user.service.PasswordService;
import com.utn.corralon.features.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication", description = "Endpoints para autenticacion y registro de usuarios")
public class AuthController {
    private final AuthService authService;
    private final UserService userService;
    private final JwtService jwtService;
    private final PasswordService passwordService;

    // Misma respuesta exista o no la cuenta: no revela que emails estan registrados.
    static final String RESET_REQUESTED =
            "Si el email está registrado, te enviamos un enlace para restablecer la contraseña.";

    @PostMapping("/login")
    @Operation(summary = "Iniciar sesion", description = "Autentica un usuario y retorna un token JWT")
    public ResponseEntity<AuthResponse> authenticateUser(
            @Valid @RequestBody AuthRequest authRequest,
            HttpServletRequest request){
        CredentialsEntity user = (CredentialsEntity) authService.authenticate(
                authRequest, request.getRemoteAddr());
        String token = jwtService.generateToken(user);
        return ResponseEntity.ok(new AuthResponse(token));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Pedir recuperacion de contrasena",
            description = "Envia un enlace de recuperacion si el email pertenece a una cuenta activa. "
                    + "La respuesta es siempre la misma")
    public ResponseEntity<String> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequestDTO forgotPasswordRequest,
            HttpServletRequest request) {
        passwordService.requestReset(forgotPasswordRequest.getEmail(), request.getRemoteAddr());
        return ResponseEntity.ok(RESET_REQUESTED);
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Restablecer contrasena",
            description = "Fija una nueva contrasena con el token recibido por correo (un solo uso, 30 minutos)")
    public ResponseEntity<Void> resetPassword(
            @Valid @RequestBody ResetPasswordRequestDTO resetPasswordRequest,
            HttpServletRequest request) {
        passwordService.resetPassword(
                resetPasswordRequest.getToken(),
                resetPasswordRequest.getNewPassword(),
                request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/register")
    @Operation(summary = "Registrar usuario",
            description = "Crea una cuenta de cliente y retorna sus datos junto con un token JWT para iniciar la sesion")
    public ResponseEntity<RegisterResponseDTO> registerUser(
            @Valid @RequestBody RegisterRequestDTO registerRequestDTO) {
        UserResponseDTO user = userService.register(registerRequestDTO);

        // Mismo token que emite el login, para la cuenta recien creada.
        String token = jwtService.generateToken(authService.loadByUsername(user.getEmail()));

        return new ResponseEntity<>(
                RegisterResponseDTO.of(user, token),
                HttpStatus.CREATED
        );
    }

}
