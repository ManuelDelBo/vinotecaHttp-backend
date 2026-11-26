package com.utn.corralon.features.auth;

import com.utn.corralon.features.user.dto.PasswordRecoveryStatusDTO;
import com.utn.corralon.features.emailVerification.dto.ResendVerificationRequestDTO;
import com.utn.corralon.features.emailVerification.dto.VerifyEmailRequestDTO;
import com.utn.corralon.features.emailVerification.service.EmailVerificationService;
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
    private final EmailVerificationService emailVerificationService;

    // Misma respuesta exista o no la cuenta pendiente: no revela que emails estan registrados.
    static final String VERIFICATION_RESENT =
            "Si el correo corresponde a una cuenta pendiente de verificación, te enviamos un nuevo enlace.";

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

    @GetMapping("/password-recovery")
    @Operation(summary = "Estado de la recuperacion de contrasena",
            description = "Indica si la recuperacion por correo esta habilitada en este servidor. "
                    + "El frontend lo usa para mostrar u ocultar la opcion. No depende de ninguna cuenta")
    public ResponseEntity<PasswordRecoveryStatusDTO> passwordRecoveryStatus() {
        return ResponseEntity.ok(new PasswordRecoveryStatusDTO(passwordService.isRecoveryEnabled()));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Pedir recuperacion de contrasena",
            description = "Envia un enlace de recuperacion si el email pertenece a una cuenta activa y verificada "
                    + "(a una cuenta pendiente le reenvia la verificacion). La respuesta es siempre la misma. "
                    + "Limites: por correo e IP, y 3 por hora por cuenta de destino")
    public ResponseEntity<String> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequestDTO forgotPasswordRequest,
            HttpServletRequest request) {
        passwordService.requestReset(forgotPasswordRequest.getEmail(), request.getRemoteAddr());
        return ResponseEntity.ok(RESET_REQUESTED);
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Restablecer contrasena",
            description = "Fija una nueva contrasena con el token recibido por correo (un solo uso, 30 minutos). "
                    + "Politica: 8 a 72 caracteres, al menos una letra y un numero, distinta de la actual. "
                    + "Si el cambio se confirma, devuelve el token de sesion de la cuenta (como el login), que el "
                    + "frontend usa cuando la persona presiona «Continuar»")
    public ResponseEntity<AuthResponse> resetPassword(
            @Valid @RequestBody ResetPasswordRequestDTO resetPasswordRequest,
            HttpServletRequest request) {
        // El servicio termina (y confirma la transaccion) ANTES de emitir la sesion: nunca hay token si
        // el cambio no se aplico.
        String username = passwordService.resetPassword(
                resetPasswordRequest.getToken(),
                resetPasswordRequest.getNewPassword(),
                request.getRemoteAddr());

        // Mismo mecanismo que el login y la verificacion de correo: roles y permisos reales de la cuenta.
        String token = jwtService.generateToken(authService.loadByUsername(username));

        return ResponseEntity.ok(new AuthResponse(token));
    }

    @PostMapping("/register")
    @Operation(summary = "Registrar usuario",
            description = "Crea una cuenta de cliente PENDIENTE de verificacion y envia un enlace a su correo. "
                    + "No inicia sesion ni entrega token: la cuenta se activa al verificar el correo. "
                    + "Si el correo pertenece a una cuenta que nunca se verifico, esa cuenta se reemplaza. "
                    + "Limites: 10 registros por IP por hora y, por correo, 60 segundos entre registros y 5 por hora")
    public ResponseEntity<RegisterResponseDTO> registerUser(
            @Valid @RequestBody RegisterRequestDTO registerRequestDTO,
            HttpServletRequest request) {
        // Antes de tocar la cuenta: cada registro puede enviar un correo a un tercero.
        emailVerificationService.checkRegistrationAllowed(
                registerRequestDTO.getEmail(), request.getRemoteAddr());

        UserResponseDTO user = userService.register(registerRequestDTO);

        return new ResponseEntity<>(RegisterResponseDTO.of(user), HttpStatus.CREATED);
    }

    @PostMapping("/verify-email")
    @Operation(summary = "Verificar correo",
            description = "Valida el token recibido por correo (un solo uso, 24 horas). Si es valido, "
                    + "verifica el correo, activa la cuenta y devuelve el token de sesion")
    public ResponseEntity<AuthResponse> verifyEmail(
            @Valid @RequestBody VerifyEmailRequestDTO verifyRequest,
            HttpServletRequest request) {
        String username = emailVerificationService.verify(verifyRequest.getToken(), request.getRemoteAddr());

        // La verificacion demostro que controla el correo: inicia la sesion.
        String token = jwtService.generateToken(authService.loadByUsername(username));

        return ResponseEntity.ok(new AuthResponse(token));
    }

    @PostMapping("/resend-verification")
    @Operation(summary = "Reenviar el enlace de verificacion",
            description = "Reenvia el enlace si el correo corresponde a una cuenta pendiente. La respuesta es "
                    + "siempre la misma. Limites: 60 segundos entre envios y 5 por hora")
    public ResponseEntity<String> resendVerification(
            @Valid @RequestBody ResendVerificationRequestDTO resendRequest,
            HttpServletRequest request) {
        emailVerificationService.resendVerification(resendRequest.getEmail(), request.getRemoteAddr());
        return ResponseEntity.ok(VERIFICATION_RESENT);
    }

}
