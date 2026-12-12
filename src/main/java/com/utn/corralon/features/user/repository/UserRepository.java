package com.utn.corralon.features.user.repository;

import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;
import com.utn.corralon.features.auth.Roles;
import com.utn.corralon.features.user.entity.UserEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<UserEntity, Long> {
    Optional<UserEntity> findByExternalId(UUID externalId);
    Optional<UserEntity> findByEmail(String email);

    /** Lectura con bloqueo por id: la limpieza de registros abandonados revalida el estado confirmado. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM UserEntity u WHERE u.id = :id")
    Optional<UserEntity> findByIdForUpdate(@Param("id") Long id);

    /** Cuentas activas que nunca verificaron su correo y se registraron antes de {@code cutoff}. */
    @Query("SELECT u.id FROM UserEntity u WHERE u.emailVerifiedAt IS NULL AND u.active = true "
            + "AND u.createdAt < :cutoff ORDER BY u.id")
    List<Long> findAbandonedRegistrationIds(@Param("cutoff") java.time.LocalDateTime cutoff,
                                            org.springframework.data.domain.Pageable pageable);

    /** Lectura con bloqueo de escritura: la eliminacion definitiva revalida el estado confirmado. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM UserEntity u WHERE u.externalId = :externalId")
    Optional<UserEntity> findByExternalIdForUpdate(@Param("externalId") UUID externalId);

    /** Destinatario de un correo masivo: id, correo y nombre. */
    interface MailRecipient {
        Long getId();
        String getEmail();
        String getName();
    }

    /**
     * Clientes a los que puede llegar un correo de campana: rol CUSTOMER, cuenta habilitada y activa y correo
     * verificado.
     */
    @Query("SELECT COUNT(u) FROM CredentialsEntity c JOIN c.usuario u JOIN c.roles r "
            + "WHERE r.role = :role AND c.enabled = true AND u.active = true AND u.emailVerifiedAt IS NOT NULL")
    long countMailAudience(@Param("role") Roles role);

    /** Solo los clientes con la cuenta confirmada reciben avisos de cliente. */
    @Query("SELECT COUNT(u) > 0 FROM CredentialsEntity c JOIN c.usuario u JOIN c.roles r "
            + "WHERE u.id = :userId AND r.role = :role AND u.emailVerifiedAt IS NOT NULL")
    boolean isVerifiedWithRole(@Param("userId") Long userId, @Param("role") Roles role);

    /** Personal activo de esos roles: recibe los avisos internos. */
    @Query("SELECT DISTINCT u FROM CredentialsEntity c JOIN c.usuario u JOIN c.roles r "
            + "WHERE r.role IN :roles AND c.enabled = true AND u.active = true")
    List<com.utn.corralon.features.user.entity.UserEntity> findActiveByRoles(@Param("roles") List<Roles> roles);

    /** Una pagina de la audiencia, ordenada por id y desde {@code afterId} (paginacion por clave, estable). */
    @Query("SELECT u.id AS id, u.email AS email, u.name AS name FROM CredentialsEntity c JOIN c.usuario u "
            + "JOIN c.roles r WHERE r.role = :role AND c.enabled = true AND u.active = true "
            + "AND u.emailVerifiedAt IS NOT NULL AND u.id > :afterId ORDER BY u.id")
    List<MailRecipient> findMailAudience(@Param("role") Roles role, @Param("afterId") Long afterId,
                                         org.springframework.data.domain.Pageable pageable);

    /**
     * Listado de gestion, paginado: activos o deshabilitados, opcionalmente de un rol. Las cuentas anonimizadas
     * (eliminadas) no se listan: se excluyen en la consulta para que las paginas y los totales sean correctos.
     */
    @Query("SELECT u FROM UserEntity u WHERE u.active = :active AND u.email NOT LIKE :hiddenEmails "
            + "AND (:role IS NULL OR EXISTS (SELECT c.id FROM CredentialsEntity c JOIN c.roles r "
            + "WHERE c.usuario = u AND r.role = :role))")
    org.springframework.data.domain.Page<UserEntity> findListing(@Param("active") boolean active,
                                                                 @Param("role") Roles role,
                                                                 @Param("hiddenEmails") String hiddenEmails,
                                                                 org.springframework.data.domain.Pageable pageable);

    boolean existsByEmail(String email);
    boolean existsByExternalId(UUID externalId);
    List<UserEntity> findAllByActiveTrue();
    List<UserEntity> findAllByActiveFalse();
}
