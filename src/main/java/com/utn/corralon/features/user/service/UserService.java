package com.utn.corralon.features.user.service;

import com.utn.corralon.exception.BusinessRuleException;
import com.utn.corralon.exception.EmailAlreadyExistsException;
import com.utn.corralon.exception.ResourceNotFoundException;
import com.utn.corralon.features.auth.*;
import com.utn.corralon.features.notifications.service.IEmailService;
import com.utn.corralon.features.user.dto.UserProfileUpdateDTO;
import com.utn.corralon.features.user.dto.UserRequestDTO;
import com.utn.corralon.features.user.dto.UserUpdateDTO;
import com.utn.corralon.features.user.dto.UserResponseDTO;
import com.utn.corralon.features.user.entity.UserEntity;
import com.utn.corralon.features.user.mapper.UserMapper;
import com.utn.corralon.features.user.repository.UserRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService implements IUserService {
    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final CredentialsRepository credentialsRepository;
    private final RolesRepository rolesRepository;
    private final PasswordEncoder passwordEncoder;
    private final IEmailService emailService;

    @Override
    @Transactional
    public UserResponseDTO create(UserRequestDTO dto) {
        validateAdministrativeRole(dto.getRole());

        if (userRepository.existsByEmail(dto.getEmail())) {
            throw new EmailAlreadyExistsException("El email ya está registrado");
        }
        UserEntity entity = userMapper.toEntity(dto);

        entity.setPassword(
                passwordEncoder.encode(dto.getPassword())
        );

        entity.setCreatedAt(LocalDateTime.now());

        UserEntity saved = userRepository.save(entity);

        RoleEntity role = rolesRepository.findByRole(dto.getRole())
                .orElseThrow(() ->
                        new RuntimeException(
                                "Role not found: " + dto.getRole()
                        )
                );

        CredentialsEntity credentials =
                CredentialsEntity.builder()
                        .username(saved.getEmail())
                        .password(saved.getPassword())
                        .enabled(true)
                        .usuario(saved)
                        .roles(Set.of(role))
                        .build();

        credentialsRepository.save(credentials);

        emailService.sendWelcomeEmail(saved.getEmail(), saved.getName());

        return userMapper.toResponse(saved, credentials);
    }

    @Override
    @Transactional
    public UserResponseDTO register(RegisterRequestDTO dto) {

        UserRequestDTO customerDto = UserRequestDTO.builder()
                .email(dto.getEmail())
                .name(dto.getName())
                .lastName(dto.getLastName())
                .password(dto.getPassword())
                .role(Roles.ROLE_CUSTOMER)
                .build();

        return createUser(customerDto);
    }

    @Override
    public List<UserResponseDTO> getAll() {
        return userRepository.findAllByActiveTrue().stream()
                .map(user -> {
                    CredentialsEntity credentials = credentialsRepository.findByUsername(user.getEmail())
                            .orElse(null);
                    return userMapper.toResponse(user, credentials);
                })
                .toList();
    }

    @Override
    public UserResponseDTO getByExternalId(UUID externalId) {
        UserEntity user = userRepository.findByExternalId(externalId)
                .filter(UserEntity::getActive)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: ", externalId));
        CredentialsEntity credentials = credentialsRepository.findByUsername(user.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("Credentials not found for user: ", externalId));
        return userMapper.toResponse(user, credentials);
    }

    @Override
    public UserResponseDTO getByEmail(String email) {
        UserEntity user = userRepository.findByEmail(email)
                .filter(UserEntity::getActive)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with email: ", email));
        CredentialsEntity credentials = credentialsRepository.findByUsername(user.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("Credentials not found for user: ", email));
        return userMapper.toResponse(user, credentials);
    }

    @Override
    @Transactional
    public UserResponseDTO update(UUID externalId, UserUpdateDTO dto, String actorUsername) {
        UserEntity entity = userRepository.findByExternalId(externalId)
                .filter(UserEntity::getActive)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Cannot be updated. User not found with ID: ",
                                externalId)
                );

        CredentialsEntity credentials =
                credentialsRepository.findByUsername(entity.getEmail())
                        .orElseThrow(() ->
                                new ResourceNotFoundException("Credentials not found for user: ", externalId)
                        );

        Roles currentRole = currentRoleOf(credentials);
        Roles requestedRole = dto.getRole() != null ? dto.getRole() : currentRole;

        if (currentRole == Roles.ROLE_CUSTOMER) {
            // De un cliente, un administrador solo edita nombre, apellido y email.
            if (requestedRole != Roles.ROLE_CUSTOMER) {
                throw new BusinessRuleException("Un cliente no puede convertirse en empleado ni en administrador.");
            }
            if (dto.getPassword() != null) {
                throw new BusinessRuleException("No se puede modificar la contraseña de un cliente.");
            }
        } else if (requestedRole != Roles.ROLE_ADMIN && requestedRole != Roles.ROLE_EMPLOYEE) {
            throw new BusinessRuleException("Un empleado o administrador no puede convertirse en cliente.");
        }

        boolean roleChanges = requestedRole != currentRole;

        if (roleChanges) {
            if (actorUsername != null && actorUsername.equalsIgnoreCase(entity.getEmail())) {
                throw new BusinessRuleException("No podés modificar tu propio rol.");
            }

            // Quitarle el rol a un administrador es, para el sistema, lo mismo
            // que deshabilitarlo: tiene que quedar otro activo. Misma
            // comprobacion con lock que la baja.
            if (currentRole == Roles.ROLE_ADMIN) {
                ensureAnotherActiveAdminRemains(credentials, externalId);
            }
        }

        String newEmail = dto.getEmail().trim();

        if (!newEmail.equalsIgnoreCase(entity.getEmail()) && userRepository.existsByEmail(newEmail)) {
            throw new EmailAlreadyExistsException("El email ya está registrado");
        }

        entity.setName(dto.getName().trim());
        entity.setLastName(dto.getLastName().trim());
        entity.setEmail(newEmail);
        credentials.setUsername(newEmail);

        boolean passwordChanged = dto.getPassword() != null
                && !passwordEncoder.matches(dto.getPassword(), entity.getPassword());

        if (passwordChanged) {
            String encoded = passwordEncoder.encode(dto.getPassword());
            entity.setPassword(encoded);
            credentials.setPassword(encoded);
        }

        if (roleChanges) {
            RoleEntity role = rolesRepository.findByRole(requestedRole)
                    .orElseThrow(() -> new IllegalStateException("Role not found: " + requestedRole));

            Set<RoleEntity> roles = new HashSet<>();
            roles.add(role);
            credentials.setRoles(roles);
        }

        UserEntity updated = userRepository.save(entity);
        credentialsRepository.save(credentials);

        if (passwordChanged) {
            emailService.sendPasswordChangedEmail(
                    updated.getEmail(),
                    updated.getName());
        }

        return userMapper.toResponse(updated, credentials);
    }

    private Roles currentRoleOf(CredentialsEntity credentials) {
        if (hasRole(credentials, Roles.ROLE_ADMIN)) {
            return Roles.ROLE_ADMIN;
        }
        if (hasRole(credentials, Roles.ROLE_EMPLOYEE)) {
            return Roles.ROLE_EMPLOYEE;
        }
        return Roles.ROLE_CUSTOMER;
    }

    @Override
    @Transactional
    public UserResponseDTO updateProfile(String email, UserProfileUpdateDTO dto) {
        UserEntity entity = userRepository.findByEmail(email)
                .filter(UserEntity::getActive)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Cannot be updated. User not found with email: ", email)
                );

        String newEmail = dto.getEmail().trim();
        boolean emailChanged = !newEmail.equals(entity.getEmail());

        if (emailChanged && userRepository.existsByEmail(newEmail)) {
            throw new EmailAlreadyExistsException("El email ya está registrado");
        }

        entity.setName(dto.getName().trim());
        entity.setLastName(dto.getLastName().trim());
        entity.setEmail(newEmail);

        UserEntity updated = userRepository.save(entity);

        CredentialsEntity credentials =
                credentialsRepository.findByUsername(email)
                        .orElseThrow(() ->
                                new ResourceNotFoundException("Credentials not found for user: ", email)
                        );

        if (!newEmail.equals(credentials.getUsername())) {
            credentials.setUsername(newEmail);
            credentialsRepository.save(credentials);
        }

        return userMapper.toResponse(updated, credentials);
    }

    @Override
    @Transactional
    public void delete(UUID externalId, String actorUsername) {
        UserEntity entity = userRepository.findByExternalId(externalId)
                .filter(UserEntity::getActive)
                .orElseThrow(() -> new ResourceNotFoundException("Cannot be deleted. User not found wit ID: ", externalId));

        if (actorUsername != null && actorUsername.equalsIgnoreCase(entity.getEmail())) {
            throw new BusinessRuleException("No podés deshabilitar tu propia cuenta.");
        }

        CredentialsEntity credentials =
                credentialsRepository.findByUsername(entity.getEmail())
                        .orElseThrow(() ->
                                new RuntimeException("Credentials not found")
                        );

        if (hasRole(credentials, Roles.ROLE_ADMIN)) {
            ensureAnotherActiveAdminRemains(credentials, externalId);
        }

        entity.setActive(false);
        credentials.setEnabled(false);

        userRepository.save(entity);    
        credentialsRepository.save(credentials);
    }

    private boolean hasRole(CredentialsEntity credentials, Roles role) {
        return credentials.getRoles() != null
                && credentials.getRoles().stream().anyMatch(r -> r.getRole() == role);
    }

    /**
     * El sistema no puede quedarse sin administradores activos.
     *
     * La comprobacion se hace con una lectura con lock sobre TODOS los
     * administradores habilitados: dos bajas simultaneas quedan en fila, y la
     * segunda ve el resultado confirmado de la primera. Sin el lock, dos
     * administradores podrian deshabilitarse entre si al mismo tiempo, cada
     * uno creyendo que todavia quedaba el otro.
     */
    private void ensureAnotherActiveAdminRemains(CredentialsEntity target, UUID targetExternalId) {
        // Lock sobre credenciales y sobre sus roles: tambien un cambio de rol
        // confirmado por otra operacion tiene que verse aca.
        List<Long> activeAdmins =
                credentialsRepository.lockEnabledIdsByRole(Roles.ROLE_ADMIN.name());

        boolean targetStillActive = activeAdmins.stream()
                .anyMatch(adminId -> adminId.equals(target.getId()));

        if (!targetStillActive) {
            // Otra operacion lo deshabilito o le quito el rol mientras
            // esperabamos el lock.
            throw new ResourceNotFoundException(
                    "Cannot be deleted. User not found wit ID: ", targetExternalId);
        }

        if (activeAdmins.size() <= 1) {
            throw new BusinessRuleException(
                    "No se puede deshabilitar al último administrador activo.");
        }
    }

    private void validateAdministrativeRole(Roles role) {

        if (role != Roles.ROLE_ADMIN && role != Roles.ROLE_EMPLOYEE) {
            throw new IllegalArgumentException(
                    "Solo se pueden crear o asignar usuarios ADMIN o EMPLOYEE"
            );
        }
    }

    private UserResponseDTO createUser(UserRequestDTO dto) {

        if (userRepository.existsByEmail(dto.getEmail())) {
            throw new EmailAlreadyExistsException("El email ya está registrado");
        }

        UserEntity entity = userMapper.toEntity(dto);

        entity.setPassword(
                passwordEncoder.encode(dto.getPassword())
        );

        entity.setCreatedAt(LocalDateTime.now());

        UserEntity saved = userRepository.save(entity);

        RoleEntity role = rolesRepository.findByRole(dto.getRole())
                .orElseThrow(() ->
                        new RuntimeException("Role not found: " + dto.getRole())
                );

        CredentialsEntity credentials = CredentialsEntity.builder()
                .username(saved.getEmail())
                .password(saved.getPassword())
                .enabled(true)
                .usuario(saved)
                .roles(Set.of(role))
                .build();

        credentialsRepository.save(credentials);

        emailService.sendWelcomeEmail(saved.getEmail(), saved.getName());

        return userMapper.toResponse(saved, credentials);
    }
    @Override
    public List<UserResponseDTO> getInactiveUsers() {
        return userRepository.findAllByActiveFalse().stream()
                .map(user -> {
                    CredentialsEntity credentials = credentialsRepository.findByUsername(user.getEmail())
                            .orElse(null);
                    return userMapper.toResponse(user, credentials);
                })
                .toList();
    }

    @Override
    @Transactional
    public void activate(UUID externalId) {
        UserEntity entity = userRepository.findByExternalId(externalId)
                .filter(user -> !user.getActive())
                .orElseThrow(() ->
                        new ResourceNotFoundException("Cannot be activated. User not found with ID: ", externalId)
                );

        CredentialsEntity credentials = credentialsRepository.findByUsername(entity.getEmail())
                .orElseThrow(() ->
                        new ResourceNotFoundException("Credentials not found for user: ", externalId)
                );

        entity.setActive(true);
        credentials.setEnabled(true);

        userRepository.save(entity);
        credentialsRepository.save(credentials);
    }

}