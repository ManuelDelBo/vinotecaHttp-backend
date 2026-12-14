package com.utn.vinoteca.features.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Datos de cobro por transferencia: una unica fila (id = 1). Sin fila, la transferencia esta deshabilitada. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "transfer_settings")
public class TransferSettingsEntity {

    public static final int SINGLE_ID = 1;

    @Id
    private Integer id = SINGLE_ID;

    @Column(nullable = false, length = 100)
    private String holder;

    @Column(nullable = false, length = 100)
    private String bank;

    @Column(nullable = false, length = 22)
    private String cbu;

    @Column(nullable = false, length = 20)
    private String alias;

    /** Solo digitos. */
    @Column(nullable = false, length = 15)
    private String whatsapp;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "updated_by_user_id")
    private Long updatedByUserId;
}
