package com.utn.vinoteca.features.user.service;

import com.utn.vinoteca.features.notifications.service.CustomerNotifier;
import com.utn.vinoteca.config.AppTime;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import com.utn.vinoteca.config.PageRequests;
import com.utn.vinoteca.features.auth.Roles;
import com.utn.vinoteca.exception.BusinessRuleException;
import com.utn.vinoteca.exception.EmailAlreadyExistsException;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.auth.*;
import com.utn.vinoteca.features.emailVerification.service.EmailVerificationService;
import com.utn.vinoteca.features.notifications.service.IEmailService;
import com.utn.vinoteca.features.user.dto.UserProfileUpdateDTO;
import com.utn.vinoteca.features.user.dto.UserRequestDTO;
import com.utn.vinoteca.features.user.dto.UserUpdateDTO;
import com.utn.vinoteca.features.user.dto.UserResponseDTO;
import com.utn.vinoteca.features.user.entity.UserEntity;
import com.utn.vinoteca.features.user.mapper.UserMapper;
import com.utn.vinoteca.features.user.repository.UserRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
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
    private final CustomerNotifier customerNotifier;
    private final IEmailService emailService;
    private final EmailVerificationService emailVerification;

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

        entity.setCreatedAt(AppTime.now());
        // El administrador responde por la cuenta: queda verificada y puede ingresar de inmediato.
        entity.setEmailVerifiedAt(AppTime.now());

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
                .birthDate(dto.getBirthDate())
                .role(Roles.ROLE_CUSTOMER)
                .build();

        return createUser(customerDto);
    }

    @Override
    public Page<UserResponseDTO> getAll(Roles role, Pageable pageable) {
        return listing(true, role, pageable);
    }

    @Override
    public UserResponseDTO getByExternalId(UUID externalId) {
        UserEntity user = userRepository.findByExternalId(externalId)
                .filter(UserEntity::getActive)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with ID: ", externalId));
        CredentialsEntity credentials = credentialsRepository.findByUsername(user.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("Credentials not found for user: ", externalId));
        UserResponseDTO dto = userMapper.toResponse(user, credentials);
        dto.setVerificationStatus(emailVerification.statusOf(user));
        return dto;
    }

    @Override
    public UserResponseDTO getByEmail(String email) {
        UserEntity user = userRepository.findByEmail(email)
                .filter(UserEntity::getActive)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with email: ", email));
        CredentialsEntity credentials = credentialsRepository.findByUsername(user.getEmail())
                .orElseThrow(() -> new ResourceNotFoundException("Credentials not found for user: ", email));
        UserResponseDTO response = userMapper.toResponse(user, credentials);
        emailVerification.pendingEmailOf(user).ifPresent(response::setPendingEmail);
        response.setBirthDate(user.getBirthDate()); // solo en el perfil propio
        return response;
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

        validateAllowedRoles(currentRole, requestedRole, dto.getPassword() != null);

        boolean roleChanges = requestedRole != currentRole;

        if (roleChanges) {
            validateRoleChange(entity, credentials, currentRole, actorUsername);
        }

        String newEmail = dto.getEmail().trim();
        boolean emailChanges = !newEmail.equalsIgnoreCase(entity.getEmail());

        if (emailChanges && userRepository.existsByEmail(newEmail)) {
            throw new EmailAlreadyExistsException("El email ya está registrado");
        }

        entity.setName(dto.getName().trim());
        entity.setLastName(dto.getLastName().trim());

        EmailChange emailChange = emailChanges
                ? applyEmailChange(entity, credentials, currentRole, newEmail)
                : EmailChange.NONE;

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
            customerNotifier.passwordChanged(updated);
        }

        if (emailChange == EmailChange.REVERIFY_REGISTRATION) {
            emailVerification.sendRegistrationVerification(updated);
        } else if (emailChange == EmailChange.PENDING_CONFIRMATION) {
            emailVerification.sendEmailChangeConfirmation(updated, newEmail);
        }

        UserResponseDTO response = userMapper.toResponse(updated, credentials);
        if (emailChange == EmailChange.PENDING_CONFIRMATION) {
            response.setPendingEmail(newEmail);
        }
        return response;
    }

    /** Que paso con el correo en una edicion hecha por un administrador. */
    private enum EmailChange {
        /** El correo no cambio, o se cambio en el acto (personal): no hay nada que enviar. */
        NONE,
        /** Cliente que todavia no verifico su cuenta: se corrige el correo y se vuelve a pedir la verificacion. */
        REVERIFY_REGISTRATION,
        /** Cliente verificado: sigue vigente el correo anterior hasta que confirme el nuevo desde su casilla. */
        PENDING_CONFIRMATION
    }

    /** De un cliente, un administrador solo edita nombre, apellido y correo; el personal no puede pasar a cliente. */
    private void validateAllowedRoles(Roles currentRole, Roles requestedRole, boolean passwordRequested) {
        if (currentRole == Roles.ROLE_CUSTOMER) {
            if (requestedRole != Roles.ROLE_CUSTOMER) {
                throw new BusinessRuleException("Un cliente no puede convertirse en empleado ni en administrador.");
            }
            if (passwordRequested) {
                throw new BusinessRuleException("No se puede modificar la contraseña de un cliente.");
            }
        } else if (requestedRole != Roles.ROLE_ADMIN && requestedRole != Roles.ROLE_EMPLOYEE) {
            throw new BusinessRuleException("Un empleado o administrador no puede convertirse en cliente.");
        }
    }

    private void validateRoleChange(UserEntity entity, CredentialsEntity credentials, Roles currentRole,
                                    String actorUsername) {
        if (actorUsername != null && actorUsername.equalsIgnoreCase(entity.getEmail())) {
            throw new BusinessRuleException("No podés modificar tu propio rol.");
        }

        // Quitarle el rol a un administrador es, para el sistema, lo mismo
        // que deshabilitarlo: tiene que quedar otro activo. Misma
        // comprobacion con lock que la baja.
        if (currentRole == Roles.ROLE_ADMIN) {
            ensureAnotherActiveAdminRemains(credentials, entity.getExternalId());
        }
    }

    private EmailChange applyEmailChange(UserEntity entity, CredentialsEntity credentials, Roles currentRole,
                                         String newEmail) {
        if (currentRole != Roles.ROLE_CUSTOMER) {
            entity.setEmail(newEmail);
            credentials.setUsername(newEmail);
            return EmailChange.NONE;
        }
        if (entity.getEmailVerifiedAt() == null) {
            entity.setEmail(newEmail);
            credentials.setUsername(newEmail);
            return EmailChange.REVERIFY_REGISTRATION;
        }
        return EmailChange.PENDING_CONFIRMATION;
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
        boolean emailChanged = !newEmail.equalsIgnoreCase(entity.getEmail());

        if (emailChanged && userRepository.existsByEmail(newEmail)) {
            throw new EmailAlreadyExistsException("El email ya está registrado");
        }

        entity.setName(dto.getName().trim());
        entity.setLastName(dto.getLastName().trim());
        entity.setBirthDate(dto.getBirthDate());

        UserEntity updated = userRepository.save(entity);

        CredentialsEntity credentials =
                credentialsRepository.findByUsername(email)
                        .orElseThrow(() ->
                                new ResourceNotFoundException("Credentials not found for user: ", email)
                        );

        // El correo actual sigue vigente (y se sigue ingresando con el) hasta que el nuevo se
        // confirme desde su casilla.
        if (emailChanged) {
            emailVerification.sendEmailChangeConfirmation(updated, newEmail);
        }

        UserResponseDTO response = userMapper.toResponse(updated, credentials);
        response.setBirthDate(updated.getBirthDate()); // solo en el perfil propio
        if (emailChanged) {
            response.setPendingEmail(newEmail);
        }
        return response;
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

    /**
     * Registro publico de un cliente. La cuenta queda PENDIENTE de verificar su correo: no inicia
     * sesion hasta confirmarlo. Si el correo es de una cuenta que nunca se verifico, esa cuenta se
     * reemplaza; una cuenta ya verificada nunca se reemplaza.
     */
    private UserResponseDTO createUser(UserRequestDTO dto) {

        Optional<UserEntity> existing = userRepository.findByEmail(dto.getEmail());

        if (existing.isPresent()) {
            return replacePendingRegistration(existing.get(), dto);
        }

        UserEntity entity = userMapper.toEntity(dto);

        entity.setPassword(
                passwordEncoder.encode(dto.getPassword())
        );

        entity.setCreatedAt(AppTime.now());
        entity.setEmailVerifiedAt(null);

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

        // Un unico correo: la verificacion hace de bienvenida.
        emailVerification.sendRegistrationVerification(saved);

        return userMapper.toResponse(saved, credentials);
    }

    /**
     * Un correo ya registrado solo se puede volver a registrar si su cuenta es un registro
     * pendiente (nunca verificado, activo, habilitado y solo cliente): esas cuentas nunca
     * tuvieron sesion ni datos. Se reemplazan los datos y la contrasena y se invalida el enlace
     * anterior, asi nadie puede reservar el correo de otra persona. Responde igual que un
     * registro nuevo.
     */
    private UserResponseDTO replacePendingRegistration(UserEntity existing, UserRequestDTO dto) {

        if (!emailVerification.isPendingRegistration(existing)) {
            throw new EmailAlreadyExistsException("El email ya está registrado");
        }

        CredentialsEntity credentials = credentialsRepository.findByUsername(existing.getEmail())
                .orElseThrow(() -> new EmailAlreadyExistsException("El email ya está registrado"));

        boolean onlyCustomer = credentials.getRoles() != null
                && credentials.getRoles().stream().allMatch(role -> role.getRole() == Roles.ROLE_CUSTOMER);

        if (!onlyCustomer) {
            throw new EmailAlreadyExistsException("El email ya está registrado");
        }

        String encoded = passwordEncoder.encode(dto.getPassword());

        existing.setName(dto.getName());
        existing.setLastName(dto.getLastName());
        existing.setBirthDate(dto.getBirthDate());
        existing.setPassword(encoded);
        // Es un registro nuevo: el plazo de 7 dias para confirmar el correo empieza de nuevo.
        existing.setCreatedAt(AppTime.now());
        credentials.setPassword(encoded);

        UserEntity saved = userRepository.save(existing);
        credentialsRepository.save(credentials);

        emailVerification.sendRegistrationVerification(saved);

        return userMapper.toResponse(saved, credentials);
    }

    @Override
    public Page<UserResponseDTO> getInactiveUsers(Roles role, Pageable pageable) {
        return listing(false, role, pageable);
    }

    @Override
    @Transactional
    public void activate(UUID externalId) {
        UserEntity entity = userRepository.findByExternalId(externalId)
                .filter(user -> !user.getActive())
                .filter(user -> !UserPurgeService.isAnonymized(user.getEmail()))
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

    private Page<UserResponseDTO> listing(boolean active, Roles role, Pageable pageable) {
        Set<Long> usersWithValidLink = emailVerification.usersWithValidLink();

        return userRepository.findListing(active, role, "%" + UserPurgeService.ANONYMIZED_DOMAIN,
                        PageRequests.of(pageable, Sort.by("id")))
                .map(user -> {
                    CredentialsEntity credentials = credentialsRepository.findByUsername(user.getEmail())
                            .orElse(null);
                    UserResponseDTO dto = userMapper.toResponse(user, credentials);
                    dto.setVerificationStatus(EmailVerificationService.statusOf(user, usersWithValidLink));
                    return dto;
                });
    }

}