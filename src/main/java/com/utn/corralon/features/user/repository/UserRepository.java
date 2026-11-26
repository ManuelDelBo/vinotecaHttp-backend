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
    boolean existsByEmail(String email);
    boolean existsByExternalId(UUID externalId);
    List<UserEntity> findAllByActiveTrue();
    List<UserEntity> findAllByActiveFalse();
}
