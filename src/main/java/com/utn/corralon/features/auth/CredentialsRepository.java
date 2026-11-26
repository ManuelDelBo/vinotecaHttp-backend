package com.utn.corralon.features.auth;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface CredentialsRepository extends JpaRepository<CredentialsEntity, Long> {
    Optional<CredentialsEntity> findByUsername(String username);

    /**
     * Estado, roles y permisos de un usuario en UNA consulta de filas planas
     * (una por permiso), sin cargar entidades. La usa el filtro JWT en cada
     * peticion autenticada.
     */
    @Query("""
            SELECT c.enabled AS enabled, r.role AS role, p.permit AS permit,
                   u.id AS userId, u.emailVerifiedAt AS emailVerifiedAt
            FROM CredentialsEntity c
            LEFT JOIN c.usuario u
            LEFT JOIN c.roles r
            LEFT JOIN r.permits p
            WHERE c.username = :username
            """)
    List<AuthorityRow> findAuthorityRowsByUsername(@Param("username") String username);

    // ---- Totales de la gestion de usuarios (usuarios ACTIVOS, por rol) ----

    @Query("""
            SELECT COUNT(DISTINCT u.id) FROM CredentialsEntity c
            JOIN c.usuario u JOIN c.roles r
            WHERE r.role = :role AND u.active = true
            """)
    long countActiveByRole(@Param("role") Roles role);

    /** Con el correo confirmado: es lo que cuenta la tarjeta de Clientes. */
    @Query("""
            SELECT COUNT(DISTINCT u.id) FROM CredentialsEntity c
            JOIN c.usuario u JOIN c.roles r
            WHERE r.role = :role AND u.active = true AND u.emailVerifiedAt IS NOT NULL
            """)
    long countActiveVerifiedByRole(@Param("role") Roles role);

    /** Sin confirmar el correo (enlace vigente o vencido). */
    @Query("""
            SELECT COUNT(DISTINCT u.id) FROM CredentialsEntity c
            JOIN c.usuario u JOIN c.roles r
            WHERE r.role = :role AND u.active = true AND u.emailVerifiedAt IS NULL
            """)
    long countActiveUnverifiedByRole(@Param("role") Roles role);

    /** Sin confirmar el correo y con el enlace de registro todavia vigente. */
    @Query("""
            SELECT COUNT(DISTINCT u.id) FROM CredentialsEntity c
            JOIN c.usuario u JOIN c.roles r
            WHERE r.role = :role AND u.active = true AND u.emailVerifiedAt IS NULL
              AND EXISTS (SELECT 1 FROM EmailVerificationTokenEntity t
                           WHERE t.user = u AND t.usedAt IS NULL AND t.expiresAt > :now
                             AND LOWER(t.email) = LOWER(u.email))
            """)
    long countActiveUnverifiedWithValidLinkByRole(@Param("role") Roles role, @Param("now") java.time.LocalDateTime now);

    interface AuthorityRow {
        Boolean getEnabled();

        Roles getRole();

        Permits getPermit();

        /** Id del usuario asociado; nulo en una credencial sin usuario (cuenta de sistema). */
        Long getUserId();

        /** Fecha de verificacion del correo; nula = cuenta pendiente. */
        java.time.LocalDateTime getEmailVerifiedAt();
    }

    /**
     * Credenciales habilitadas que tienen el rol indicado, bloqueadas para
     * escritura. Es una lectura con lock: devuelve el estado confirmado en
     * la base (no la foto de la transaccion) y hace esperar a cualquier otra
     * transaccion que quiera deshabilitar a uno de esos usuarios.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT c
            FROM CredentialsEntity c
            JOIN c.roles r
            WHERE r.role = :role AND c.enabled = true
            """)
    List<CredentialsEntity> findEnabledByRoleForUpdate(@Param("role") Roles role);

    /**
     * Ids de las credenciales habilitadas que tienen el rol, con lock sobre
     * las credenciales Y sobre sus filas de roles.
     *
     * La consulta anterior solo bloquea la tabla de credenciales: la relacion
     * con los roles la lee de la foto de la transaccion, asi que no ve un
     * cambio de rol confirmado por otra mientras esperaba. Aca todas las
     * tablas se leen con lock, es decir, en su estado confirmado. Es SQL
     * nativo porque JPQL no permite pedir el lock sobre la tabla intermedia.
     */
    @Query(value = """
            SELECT c.id
            FROM credentials_entity c
            JOIN credentials_roles cr ON cr.credential_id = c.id
            JOIN role_entity r ON r.id = cr.role_id
            WHERE r.role = :role AND c.enabled = true
            ORDER BY c.id
            FOR UPDATE
            """, nativeQuery = true)
    List<Long> lockEnabledIdsByRole(@Param("role") String role);
}
