package com.utn.vinoteca.features.user.service;

import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.auth.CredentialsEntity;
import com.utn.vinoteca.features.auth.CredentialsRepository;
import com.utn.vinoteca.features.auth.RoleEntity;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.features.auth.RolesRepository;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.mapper.UserMapper;
import com.utn.vinoteca.features.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * USR-04. Nadie puede deshabilitar su propia cuenta ni dejar al sistema sin
 * administradores activos.
 */
@ExtendWith(MockitoExtension.class)
class UserServiceDeactivationTest {

    private static final String ACTOR = "admin.actor@test.com";

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserMapper userMapper;

    @Mock
    private CredentialsRepository credentialsRepository;

    @Mock
    private RolesRepository rolesRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private IEmailService emailService;

    @Mock
    private com.utn.vinoteca.features.notifications.service.CustomerNotifier customerNotifier;

    @InjectMocks
    private UserService userService;

    @Test
    void delete_shouldDisableAnotherAdminWhenMoreThanOneIsActive() {
        Account target = account(2L, "otro.admin@test.com", Roles.ROLE_ADMIN);
        Account actor = account(1L, ACTOR, Roles.ROLE_ADMIN);
        stub(target);
        when(credentialsRepository.lockEnabledIdsByRole("ROLE_ADMIN"))
                .thenReturn(List.of(actor.credentials.getId(), target.credentials.getId()));

        userService.delete(target.user.getExternalId(), ACTOR);

        assertThat(target.user.getActive()).isFalse();
        assertThat(target.credentials.getEnabled()).isFalse();
        verify(userRepository).save(target.user);
        verify(credentialsRepository).save(target.credentials);
    }

    @Test
    void delete_shouldRejectDisablingYourOwnAccount() {
        Account self = account(1L, ACTOR, Roles.ROLE_ADMIN);
        when(userRepository.findByExternalId(self.user.getExternalId()))
                .thenReturn(Optional.of(self.user));

        // Tampoco con otra combinacion de mayusculas.
        assertThatThrownBy(() -> userService.delete(self.user.getExternalId(), "Admin.Actor@Test.com"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("No podés deshabilitar tu propia cuenta.");

        assertThat(self.user.getActive()).isTrue();
        verify(userRepository, never()).save(any());
        verify(credentialsRepository, never()).save(any());
    }

    @Test
    void delete_shouldRejectDisablingTheLastActiveAdmin() {
        Account lastAdmin = account(2L, "ultimo.admin@test.com", Roles.ROLE_ADMIN);
        stub(lastAdmin);
        when(credentialsRepository.lockEnabledIdsByRole("ROLE_ADMIN"))
                .thenReturn(List.of(lastAdmin.credentials.getId()));

        assertThatThrownBy(() -> userService.delete(lastAdmin.user.getExternalId(), ACTOR))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessage("No se puede deshabilitar al último administrador activo.");

        assertThat(lastAdmin.user.getActive()).isTrue();
        assertThat(lastAdmin.credentials.getEnabled()).isTrue();
        verify(userRepository, never()).save(any());
        verify(credentialsRepository, never()).save(any());
    }

    @Test
    void delete_shouldNotDisableAgainAnAdminThatAnotherOperationJustDisabled() {
        Account target = account(2L, "otro.admin@test.com", Roles.ROLE_ADMIN);
        Account actor = account(1L, ACTOR, Roles.ROLE_ADMIN);
        stub(target);
        // Bajo lock, el objetivo ya no figura entre los administradores habilitados.
        when(credentialsRepository.lockEnabledIdsByRole("ROLE_ADMIN"))
                .thenReturn(List.of(actor.credentials.getId()));

        assertThatThrownBy(() -> userService.delete(target.user.getExternalId(), ACTOR))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(userRepository, never()).save(any());
    }

    @Test
    void delete_shouldDisableNonAdminUsersWithoutLockingAdministrators() {
        Account employee = account(3L, "empleado@test.com", Roles.ROLE_EMPLOYEE);
        stub(employee);

        userService.delete(employee.user.getExternalId(), ACTOR);

        assertThat(employee.user.getActive()).isFalse();
        assertThat(employee.credentials.getEnabled()).isFalse();
        verify(credentialsRepository, never()).lockEnabledIdsByRole(any());
    }

    @Test
    void delete_shouldRejectAnUnknownOrAlreadyDisabledUser() {
        UUID unknown = UUID.randomUUID();
        when(userRepository.findByExternalId(unknown)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.delete(unknown, ACTOR))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    private void stub(Account account) {
        when(userRepository.findByExternalId(account.user.getExternalId()))
                .thenReturn(Optional.of(account.user));
        when(credentialsRepository.findByUsername(account.user.getEmail()))
                .thenReturn(Optional.of(account.credentials));
    }

    private Account account(long id, String email, Roles role) {
        UserEntity user = UserEntity.builder()
                .id(id)
                .externalId(UUID.randomUUID())
                .email(email)
                .name("Nombre")
                .lastName("Apellido")
                .active(true)
                .build();

        Set<RoleEntity> roles = new HashSet<>();
        roles.add(new RoleEntity(role));

        CredentialsEntity credentials = CredentialsEntity.builder()
                .id(id)
                .username(email)
                .enabled(true)
                .usuario(user)
                .roles(roles)
                .build();

        return new Account(user, credentials);
    }

    private record Account(UserEntity user, CredentialsEntity credentials) {
    }
}
