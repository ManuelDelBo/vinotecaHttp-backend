package com.utn.corralon.features.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AccountStatusUserDetailsChecker;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsChecker;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Estado actual de un usuario para autenticar una peticion con token.
 *
 * El token solo identifica al usuario: si la cuenta sigue habilitada y que
 * permisos tiene se lee de la base en cada peticion. Asi, deshabilitar una
 * cuenta o cambiarle el rol tiene efecto inmediato, sin esperar a que venza
 * el token.
 *
 * Usa una unica consulta de solo lectura que trae estado, roles y permisos
 * como filas planas, sin cargar entidades.
 */
@Service
@RequiredArgsConstructor
public class RequestAuthenticationService {

    private final CredentialsRepository credentialsRepository;

    // Verificaciones estandar de Spring Security sobre el estado de la cuenta
    // (deshabilitada, bloqueada, expirada).
    private final UserDetailsChecker accountStatusChecker = new AccountStatusUserDetailsChecker();

    /**
     * @throws AuthenticationException si el usuario ya no existe o su cuenta
     *                                 no esta en condiciones de operar
     */
    public UserDetails loadActiveUser(String username) {
        List<CredentialsRepository.AuthorityRow> rows =
                credentialsRepository.findAuthorityRowsByUsername(username);

        if (rows.isEmpty()) {
            // Mismo mensaje que una credencial invalida: no se informa si el
            // usuario existe.
            throw new BadCredentialsException("User no longer exists");
        }

        // Cuenta pendiente de verificar su correo: no puede operar, ni siquiera con un token
        // (por ejemplo, de una sesion anterior). Una credencial sin usuario no tiene correo
        // que verificar.
        CredentialsRepository.AuthorityRow first = rows.get(0);
        if (first.getUserId() != null && first.getEmailVerifiedAt() == null) {
            throw new BadCredentialsException("Email not verified");
        }

        Set<GrantedAuthority> authorities = new LinkedHashSet<>();

        for (CredentialsRepository.AuthorityRow row : rows) {
            if (row.getRole() != null) {
                authorities.add(new SimpleGrantedAuthority(row.getRole().name()));
            }
            if (row.getPermit() != null) {
                authorities.add(new SimpleGrantedAuthority(row.getPermit().name()));
            }
        }

        UserDetails user = User.withUsername(username)
                .password("")
                .authorities(authorities)
                .disabled(!Boolean.TRUE.equals(rows.get(0).getEnabled()))
                .build();

        accountStatusChecker.check(user);

        return user;
    }
}
