package com.utn.vinoteca.features.imageStorage.pending;

import com.utn.vinoteca.features.imageStorage.model.PendingReason;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/**
 * Recurso de Cloudinary que hay que eliminar mas tarde (tabla cloudinary_pending_deletions, V9_02). Las filas nunca se
 * borran: al confirmar la eliminacion se completa {@code completedAt}. Las fechas son hora de Argentina. Solo se escribe
 * con las consultas del repositorio (atomicas).
 */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "cloudinary_pending_deletions")
public class CloudinaryPendingDeletionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true, length = 255)
    private String publicId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "reason", nullable = false, length = 30)
    private PendingReason reason;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_error", length = 500)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "last_attempt_at")
    private LocalDateTime lastAttemptAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;
}
