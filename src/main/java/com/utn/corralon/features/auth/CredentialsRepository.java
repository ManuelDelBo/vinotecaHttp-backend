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
            SELECT c.enabled AS enabled, r.role AS role, p.permit AS permit
            FROM CredentialsEntity c
            LEFT JOIN c.roles r
            LEFT JOIN r.permits p
            WHERE c.username = :username
            """)
    List<AuthorityRow> findAuthorityRowsByUsername(@Param("username") String username);

    interface AuthorityRow {
        Boolean getEnabled();

        Roles getRole();

        Permits getPermit();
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
}
