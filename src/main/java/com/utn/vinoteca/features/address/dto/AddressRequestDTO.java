package com.utn.vinoteca.features.address.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.*;

import java.math.BigDecimal;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AddressRequestDTO {

    @NotBlank(message = "Street is required")
    @Size(max = 255, message = "Street must have at most 255 characters")
    private String street;

    @NotBlank(message = "Street number is required")
    @Size(max = 255, message = "Street number must have at most 255 characters")
    private String streetNumber;

    @Size(max = 255, message = "Floor must have at most 255 characters")
    private String floor;

    @Size(max = 255, message = "Apartment number must have at most 255 characters")
    private String apartmentNumber;

    @NotBlank(message = "City is required")
    @Size(max = 255, message = "City must have at most 255 characters")
    private String city;

    @NotBlank(message = "Zip code is required")
    @Size(max = 255, message = "Zip code must have at most 255 characters")
    private String zipCode;

    /** Opcional. Ausente conserva la guardada; en blanco la borra. */
    @Size(max = 100, message = "Province must have at most 100 characters")
    private String province;

    /** Solo AR (se acepta en minusculas). Obligatorio al crear; al editar, ausente conserva el guardado. */
    @Pattern(regexp = "^\\s*([A-Za-z]{2})?\\s*$", message = "Country code must have two letters")
    private String countryCode;

    /** Obligatorio al crear: latitud y longitud se envian juntas y con {@code locationConfirmed = true}. */
    @DecimalMin(value = "-90", message = "Latitude must be between -90 and 90")
    @DecimalMax(value = "90", message = "Latitude must be between -90 and 90")
    // El rango no alcanza: 1e-999999999 esta "entre -90 y 90" y no se puede redondear. Se limitan los decimales.
    @Digits(integer = 3, fraction = 30, message = "Latitude has too many digits")
    private BigDecimal latitude;

    @DecimalMin(value = "-180", message = "Longitude must be between -180 and 180")
    @DecimalMax(value = "180", message = "Longitude must be between -180 and 180")
    @Digits(integer = 3, fraction = 30, message = "Longitude has too many digits")
    private BigDecimal longitude;

    /** {@code true} confirma el punto enviado; ausente conserva el guardado; {@code false} se rechaza. */
    private Boolean locationConfirmed;

    /**
     * Campo mantenido por compatibilidad con clientes existentes.
     * Nunca se utiliza como fuente de identidad: el propietario de la
     * dirección siempre se deriva del usuario autenticado (JWT).
     */
    private UUID userExternalId;
}
