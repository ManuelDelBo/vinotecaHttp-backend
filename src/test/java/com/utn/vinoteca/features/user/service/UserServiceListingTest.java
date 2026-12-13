package com.utn.vinoteca.features.user.service;

import com.utn.vinoteca.features.auth.CredentialsRepository;
import com.utn.vinoteca.features.auth.RolesRepository;
import com.utn.vinoteca.features.emailVerification.service.EmailVerificationService;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.user.dto.UserResponseDTO;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.mapper.UserMapper;
import com.utn.vinoteca.features.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.modelmapper.ModelMapper;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceListingTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private CredentialsRepository credentialsRepository;

    @Mock
    private RolesRepository rolesRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private IEmailService emailService;

    @Mock
    private EmailVerificationService emailVerification;

    private UserService userService;

    private UserEntity userWithoutCredentials() {
        UserEntity user = new UserEntity();
        user.setEmail("sin.credenciales@test.com");
        user.setName("Sin");
        user.setLastName("Credenciales");
        user.setActive(true);
        return user;
    }

    private UserService service() {
        return new UserService(userRepository, new UserMapper(new ModelMapper()),
                credentialsRepository, rolesRepository, passwordEncoder,
                org.mockito.Mockito.mock(com.utn.vinoteca.features.notifications.service.CustomerNotifier.class),
                emailService, emailVerification);
    }

    @Test
    void getAll_doesNotFailWhenAUserHasNoCredentials() {
        UserEntity orphan = userWithoutCredentials();
        when(userRepository.findListing(eq(true), isNull(), anyString(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(orphan)));
        when(credentialsRepository.findByUsername(orphan.getEmail())).thenReturn(Optional.empty());

        List<UserResponseDTO> users = service().getAll(null, PageRequest.of(0, 20)).getContent();

        assertThat(users).hasSize(1);
        assertThat(users.get(0).getRoles()).isEmpty();
    }

    @Test
    void getInactiveUsers_doesNotFailWhenAUserHasNoCredentials() {
        UserEntity orphan = userWithoutCredentials();
        orphan.setActive(false);
        when(userRepository.findListing(eq(false), isNull(), anyString(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(orphan)));
        when(credentialsRepository.findByUsername(orphan.getEmail())).thenReturn(Optional.empty());

        assertThat(service().getInactiveUsers(null, PageRequest.of(0, 20)).getContent()).hasSize(1);
    }
}
