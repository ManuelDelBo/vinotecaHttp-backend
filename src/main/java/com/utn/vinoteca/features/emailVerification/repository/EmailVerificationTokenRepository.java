package com.utn.vinoteca.features.emailVerification.repository;

import com.utn.vinoteca.features.emailVerification.entity.EmailVerificationTokenEntity;
import com.utn.vinoteca.features.user.entity.UserEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface EmailVerificationTokenRepository extends JpaRepository<EmailVerificationTokenEntity, Long> {

    Optional<EmailVerificationTokenEntity> findByTokenHash(String tokenHash);

    /**
     * Marca el token como usado SOLO si sigue sin usar y sin vencer. Es una unica
     * sentencia atomica: de dos verificaciones simultaneas con el mismo token,
     * solo una recibe 1; la otra recibe 0.
     */
    @Modifying
    @Query("""
            UPDATE EmailVerificationTokenEntity t
               SET t.usedAt = :now
             WHERE t.id = :id AND t.usedAt IS NULL AND t.expiresAt > :now
            """)
    int markUsed(@Param("id") Long id, @Param("now") LocalDateTime now);

    /** Invalida los tokens pendientes del usuario (se conservan para contar los envios). */
    @Modifying
    @Query("""
            UPDATE EmailVerificationTokenEntity t
               SET t.usedAt = :now
             WHERE t.user = :user AND t.usedAt IS NULL
            """)
    int invalidatePending(@Param("user") UserEntity user, @Param("now") LocalDateTime now);

    /**
     * Ids de los usuarios con un enlace de VERIFICACION DE REGISTRO vigente (sin usar y sin vencer, y
     * para su direccion actual: un enlace de cambio de correo no cuenta).
     */
    @Query("""
            SELECT DISTINCT t.user.id FROM EmailVerificationTokenEntity t
             WHERE t.usedAt IS NULL AND t.expiresAt > :now AND LOWER(t.email) = LOWER(t.user.email)
            """)
    List<Long> findUserIdsWithValidRegistrationLink(@Param("now") LocalDateTime now);

    /** Borra todos los tokens del usuario (eliminacion definitiva de la cuenta). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM EmailVerificationTokenEntity t WHERE t.user = :user")
    int deleteByUser(@Param("user") UserEntity user);

    /** Tokens emitidos al usuario desde el instante indicado, usados o no. */
    long countByUserAndCreatedAtAfter(UserEntity user, LocalDateTime since);

    /** Tokens vigentes del usuario, del mas reciente al mas antiguo. */
    @Query("""
            SELECT t FROM EmailVerificationTokenEntity t
             WHERE t.user = :user AND t.usedAt IS NULL AND t.expiresAt > :now
             ORDER BY t.createdAt DESC
            """)
    List<EmailVerificationTokenEntity> findActiveByUser(@Param("user") UserEntity user,
                                                        @Param("now") LocalDateTime now);

    /** Limpieza: tokens vencidos o usados antes del limite. */
    @Modifying
    @Query("""
            DELETE FROM EmailVerificationTokenEntity t
             WHERE t.expiresAt < :cutoff OR (t.usedAt IS NOT NULL AND t.usedAt < :cutoff)
            """)
    int purgeBefore(@Param("cutoff") LocalDateTime cutoff);
}
