package com.utn.vinoteca.features.emailVerification.entity;

import com.utn.vinoteca.features.user.entity.UserEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Token de verificacion de correo. Solo se guarda el HASH SHA-256 (hex) del
 * token: el valor real viaja unicamente en el correo y no se puede recuperar
 * desde la base.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Entity
@Table(name = "email_verification_tokens")
public class EmailVerificationTokenEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;

    /**
     * Direccion que confirma el token. Si coincide con la del usuario, es la
     * verificacion del registro; si es otra, es la confirmacion de un cambio.
     */
    @Column(name = "email", nullable = false)
    private String email;

    @Column(name = "tokenHash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "createdAt", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "expiresAt", nullable = false)
    private LocalDateTime expiresAt;

    /** Fecha de uso o de invalidacion (reenvio, verificacion posterior). */
    @Column(name = "usedAt")
    private LocalDateTime usedAt;
}
