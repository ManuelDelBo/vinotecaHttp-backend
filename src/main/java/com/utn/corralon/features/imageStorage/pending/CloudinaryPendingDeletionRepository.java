package com.utn.corralon.features.imageStorage.pending;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface CloudinaryPendingDeletionRepository extends JpaRepository<CloudinaryPendingDeletionEntity, Long> {

    Optional<CloudinaryPendingDeletionEntity> findByPublicId(String publicId);

    /**
     * Abre la fila del recurso, nueva o reabierta (UNIQUE public_id), con los intentos en cero. {@code created_at} es el
     * momento desde el que esta abierta.
     */
    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO cloudinary_pending_deletions (public_id, reason, attempts, last_error, created_at)
            VALUES (:publicId, :reason, 0, :error, :now)
            ON DUPLICATE KEY UPDATE reason = :reason, attempts = 0, last_error = :error, created_at = :now,
                                    last_attempt_at = NULL, completed_at = NULL
            """, nativeQuery = true)
    void upsert(@Param("publicId") String publicId, @Param("reason") String reason, @Param("error") String error,
                @Param("now") LocalDateTime now);

    /** Reabre para una nueva subida, salvo que se lo este borrando ahora. */
    @Modifying
    @Transactional
    @Query(value = """
            UPDATE cloudinary_pending_deletions
               SET reason = 'UPLOAD_COMPENSATION_FAILED', attempts = 0, last_error = NULL, created_at = :now,
                   last_attempt_at = NULL, completed_at = NULL
             WHERE public_id = :publicId
               AND NOT (completed_at IS NULL AND last_attempt_at IS NOT NULL AND last_attempt_at > :busySince)
            """, nativeQuery = true)
    int reopenForUpload(@Param("publicId") String publicId, @Param("now") LocalDateTime now,
                        @Param("busySince") LocalDateTime busySince);

    /** Cierra la anotacion de una subida; falla (0) si ya se intento borrar el recurso. */
    @Modifying
    @Transactional
    @Query("""
            UPDATE CloudinaryPendingDeletionEntity p SET p.completedAt = :now, p.lastError = :note
             WHERE p.publicId = :publicId AND p.completedAt IS NULL AND p.attempts = 0
            """)
    int closeAsLinked(@Param("publicId") String publicId, @Param("note") String note, @Param("now") LocalDateTime now);

    /**
     * Pendientes abiertos que todavia admiten intentos, los menos intentados y mas antiguos primero. Una subida sin
     * referencia y sin intentos solo se toma despues del margen ({@code uploadsOpenedBefore}): puede estar en curso.
     */
    @Query("""
            SELECT p FROM CloudinaryPendingDeletionEntity p
             WHERE p.completedAt IS NULL AND p.attempts < :maxAttempts
               AND (p.lastAttemptAt IS NULL OR p.lastAttemptAt <= :retryBefore)
               AND (p.reason = com.utn.corralon.features.imageStorage.model.PendingReason.DELETE_FAILED
                    OR p.attempts > 0 OR p.createdAt <= :uploadsOpenedBefore)
             ORDER BY p.attempts, p.createdAt, p.id
            """)
    List<CloudinaryPendingDeletionEntity> findDue(@Param("maxAttempts") int maxAttempts,
                                                  @Param("retryBefore") LocalDateTime retryBefore,
                                                  @Param("uploadsOpenedBefore") LocalDateTime uploadsOpenedBefore,
                                                  Pageable pageable);

    /**
     * Reserva un pendiente para procesarlo: solo tiene exito (1) si nadie lo toco desde que se leyo. Dos procesos (o dos
     * instancias de la aplicacion) nunca reservan el mismo estado.
     */
    @Modifying
    @Transactional
    @Query("""
            UPDATE CloudinaryPendingDeletionEntity p
               SET p.attempts = p.attempts + 1, p.lastAttemptAt = :now
             WHERE p.id = :id AND p.completedAt IS NULL AND p.attempts = :expectedAttempts
               AND (p.lastAttemptAt IS NULL OR p.lastAttemptAt <= :retryBefore)
            """)
    int claim(@Param("id") Long id, @Param("expectedAttempts") int expectedAttempts,
              @Param("retryBefore") LocalDateTime retryBefore, @Param("now") LocalDateTime now);

    @Modifying
    @Transactional
    @Query("""
            UPDATE CloudinaryPendingDeletionEntity p SET p.attempts = 1, p.lastAttemptAt = :now
             WHERE p.publicId = :publicId AND p.completedAt IS NULL AND p.attempts = 0
            """)
    int claimFirst(@Param("publicId") String publicId, @Param("now") LocalDateTime now);

    /** Solo si nadie reabrio la fila desde la reserva (mismo numero de intento). */
    @Modifying
    @Transactional
    @Query("""
            UPDATE CloudinaryPendingDeletionEntity p SET p.completedAt = :now, p.lastError = NULL
             WHERE p.publicId = :publicId AND p.attempts = :attempt AND p.completedAt IS NULL
            """)
    void markCompleted(@Param("publicId") String publicId, @Param("attempt") int attempt, @Param("now") LocalDateTime now);

    @Modifying
    @Transactional
    @Query("""
            UPDATE CloudinaryPendingDeletionEntity p SET p.lastError = :error
             WHERE p.publicId = :publicId AND p.attempts = :attempt AND p.completedAt IS NULL
            """)
    void markFailed(@Param("publicId") String publicId, @Param("attempt") int attempt, @Param("error") String error);

    /** Cuantas imagenes o portadas usan ese identificador o esa ruta. */
    @Query(value = """
            SELECT (SELECT COUNT(*) FROM product_images WHERE public_id = :value OR image_path = :value)
                 + (SELECT COUNT(*) FROM campaigns WHERE cover_public_id = :value OR cover_image_path = :value)
            """, nativeQuery = true)
    long countReferences(@Param("value") String value);
}
