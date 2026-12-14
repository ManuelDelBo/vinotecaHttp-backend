package com.utn.vinoteca.features.cart.entity;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.features.cart.dto.CartTransferStrategy;
import com.utn.vinoteca.features.user.entity.UserEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** Una transferencia de carrito de invitado ya aplicada (idempotencia). Ver db/manual/etapa5. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "cart_transfers", uniqueConstraints = {
        @UniqueConstraint(name = "uk_cart_transfers_user_transfer", columnNames = {"user_id", "transfer_id"})
})
public class CartTransferEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;

    @Column(name = "transfer_id", nullable = false, length = 36)
    private String transferId;

    @Enumerated(EnumType.STRING)
    @Column(name = "strategy", nullable = false, length = 16)
    private CartTransferStrategy strategy;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "transferred_lines", nullable = false)
    private Integer transferredLines;

    @Column(name = "skipped_lines", nullable = false)
    private Integer skippedLines;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) {
            createdAt = AppTime.now();
        }
    }
}
