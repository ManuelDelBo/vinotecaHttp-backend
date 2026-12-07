package com.utn.corralon.features.address.entity;

import com.utn.corralon.features.user.entity.UserEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Entity
@Table(name = "addresses")
@SQLRestriction("active = true")
public class AddressEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "externalId", nullable = false, unique = true, updatable = false)
    @UuidGenerator
    private UUID externalId = UUID.randomUUID();

    @Column(name = "street", nullable = false)
    private String street;
    @Column(name = "streetNumber", nullable = false)
    private String streetNumber;
    @Column(name = "floor", nullable = true)
    private String floor;
    @Column(name = "apartmentNumber", nullable = true)
    private String apartmentNumber;
    @Column(name = "city", nullable = false)
    private String city;
    @Column(name = "zip_code", nullable = false)
    private String zipCode;

    // Etapa 10: datos geograficos opcionales (nulos en las direcciones anteriores).
    @Column(name = "province", length = 100)
    private String province;

    @Column(name = "countryCode", length = 2)
    private String countryCode;

    @Column(name = "latitude", precision = 9, scale = 6)
    private BigDecimal latitude;

    @Column(name = "longitude", precision = 9, scale = 6)
    private BigDecimal longitude;

    /** Cuando el cliente confirmo el punto (hora de Argentina). Nulo si no hay punto. */
    @Column(name = "locationConfirmedAt")
    private LocalDateTime locationConfirmedAt;
    @Column(nullable = false)
    private Boolean active = true;

    @ManyToOne()
    @JoinColumn(name = "user_id", nullable = false)
    private UserEntity user;
}
