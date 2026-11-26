package com.utn.corralon.features.auth;

import com.utn.corralon.exception.EmailNotVerifiedException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final CredentialsRepository credentialsRepository;
    private final AuthenticationManager authenticationManager;
    private final LoginAttemptService loginAttemptService;

    /**
     * Verifica las credenciales aplicando el limite de intentos.
     *
     * @param clientAddress direccion desde la que llega el pedido; junto con
     *                      el usuario identifica a quien se le cuentan los
     *                      intentos
     */
    public UserDetails authenticate(AuthRequest input, String clientAddress) {
        String attemptKey = loginAttemptService.keyFor(input.username(), clientAddress);

        // Se reserva el intento antes de comprobar la contrasena (lanza 429
        // si esta bloqueado).
        loginAttemptService.registerAttempt(attemptKey);

        try {
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            input.username(),
                            input.password()
                    )
            );
        } catch (AuthenticationException e) {
            loginAttemptService.registerFailure(attemptKey);
            throw e;
        }

        loginAttemptService.registerSuccess(attemptKey);

        UserDetails details = loadByUsername(input.username());

        // Contrasena correcta pero correo sin verificar: no se entrega sesion. Recien aca
        // (y no antes) se informa el motivo, asi que no revela que cuentas existen.
        if (details instanceof CredentialsEntity credentials && !isEmailVerified(credentials)) {
            throw new EmailNotVerifiedException();
        }

        return details;
    }

    /** Una credencial sin usuario asociado no tiene correo que verificar. */
    static boolean isEmailVerified(CredentialsEntity credentials) {
        return credentials.getUsuario() == null || credentials.getUsuario().getEmailVerifiedAt() != null;
    }

    /**
     * Credenciales de un usuario ya verificado (login correcto o cuenta
     * recien registrada), para emitir su token.
     */
    public UserDetails loadByUsername(String username) {
        return credentialsRepository.findByUsername(username).orElseThrow(
                () -> new UsernameNotFoundException("Usuario no encontrado")
        );
    }

}
