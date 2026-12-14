package com.utn.vinoteca.features.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SEG-02. Estado y permisos del usuario, leidos de la base en cada peticion.
 */
@ExtendWith(MockitoExtension.class)
class RequestAuthenticationServiceTest {

    private static final String USERNAME = "ana@test.com";

    @Mock
    private CredentialsRepository credentialsRepository;

    @InjectMocks
    private RequestAuthenticationService service;

    @Test
    void buildsTheAuthoritiesFromTheCurrentRolesAndPermits() {
        when(credentialsRepository.findAuthorityRowsByUsername(USERNAME)).thenReturn(List.of(
                row(true, Roles.ROLE_CUSTOMER, Permits.CART_READ),
                row(true, Roles.ROLE_CUSTOMER, Permits.CART_CHECKOUT)));

        UserDetails user = service.loadActiveUser(USERNAME);

        assertThat(user.getUsername()).isEqualTo(USERNAME);
        assertThat(user.getAuthorities())
                .extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_CUSTOMER", "CART_READ", "CART_CHECKOUT");

        // Una sola consulta por peticion.
        verify(credentialsRepository, times(1)).findAuthorityRowsByUsername(USERNAME);
    }

    @Test
    void acceptsAUserWithoutRoles() {
        when(credentialsRepository.findAuthorityRowsByUsername(USERNAME))
                .thenReturn(List.of(row(true, null, null)));

        assertThat(service.loadActiveUser(USERNAME).getAuthorities()).isEmpty();
    }

    @Test
    void rejectsADisabledAccount() {
        when(credentialsRepository.findAuthorityRowsByUsername(USERNAME))
                .thenReturn(List.of(row(false, Roles.ROLE_CUSTOMER, Permits.CART_READ)));

        assertThatThrownBy(() -> service.loadActiveUser(USERNAME))
                .isInstanceOf(DisabledException.class);
    }

    @Test
    void rejectsAUserThatNoLongerExistsWithoutRevealingIt() {
        when(credentialsRepository.findAuthorityRowsByUsername(USERNAME)).thenReturn(List.of());

        assertThatThrownBy(() -> service.loadActiveUser(USERNAME))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void rejectsAnAccountWhoseEmailIsNotVerified_evenWithAValidToken() {
        when(credentialsRepository.findAuthorityRowsByUsername(USERNAME))
                .thenReturn(List.of(row(true, Roles.ROLE_CUSTOMER, Permits.CART_READ, 1L, null)));

        assertThatThrownBy(() -> service.loadActiveUser(USERNAME))
                .isInstanceOf(BadCredentialsException.class)
                .hasMessageContaining("not verified");
    }

    @Test
    void acceptsACredentialWithoutAnAssociatedUser_becauseThereIsNoMailboxToVerify() {
        when(credentialsRepository.findAuthorityRowsByUsername(USERNAME))
                .thenReturn(List.of(row(true, Roles.ROLE_ADMIN, Permits.USER_LIST, null, null)));

        assertThatCode(() -> service.loadActiveUser(USERNAME)).doesNotThrowAnyException();
    }

    private static CredentialsRepository.AuthorityRow row(Boolean enabled, Roles role, Permits permit) {
        // Usuario verificado (caso comun).
        return row(enabled, role, permit, 1L, LocalDateTime.of(2026, 1, 1, 10, 0));
    }

    private static CredentialsRepository.AuthorityRow row(Boolean enabled, Roles role, Permits permit,
                                                          Long userId, LocalDateTime emailVerifiedAt) {
        return new CredentialsRepository.AuthorityRow() {
            @Override
            public Boolean getEnabled() {
                return enabled;
            }

            @Override
            public Roles getRole() {
                return role;
            }

            @Override
            public Permits getPermit() {
                return permit;
            }

            @Override
            public Long getUserId() {
                return userId;
            }

            @Override
            public LocalDateTime getEmailVerifiedAt() {
                return emailVerifiedAt;
            }
        };
    }
}
