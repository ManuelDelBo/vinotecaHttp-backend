package com.utn.corralon.features.address.dto;
import lombok.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder

public class AddressResponseDTO{

    private UUID externalId;

    private String street;

    private String streetNumber;

    private String floor;

    private String apartmentNumber;

    private String city;

    private String zipCode;
    private String province;
    private String countryCode;
    private BigDecimal latitude;
    private BigDecimal longitude;
    private LocalDateTime locationConfirmedAt;

    private UUID userExternalId;

}

