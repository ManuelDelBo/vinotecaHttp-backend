package com.utn.corralon.features.stockSettings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Configuracion general del stock: una unica fila (id = 1, la base no admite otra). */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "stock_settings")
public class StockSettingsEntity {

    public static final int SINGLE_ID = 1;

    @Id
    private Integer id = SINGLE_ID;

    @Column(name = "low_stock_threshold", nullable = false)
    private int lowStockThreshold;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "updated_by_user_id")
    private Long updatedByUserId;
}
