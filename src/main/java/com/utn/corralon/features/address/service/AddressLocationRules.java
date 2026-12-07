package com.utn.corralon.features.address.service;

import com.utn.corralon.exception.BadRequestException;
import com.utn.corralon.features.address.dto.AddressRequestDTO;
import com.utn.corralon.features.address.entity.AddressEntity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;

/**
 * Como se aplica un pedido de alta o edicion sobre una direccion y que se exige para enviar a ella. Solo hay envios
 * dentro de Argentina y toda direccion que se guarda queda con pais AR y un punto confirmado por el cliente; la fecha de
 * confirmacion la pone el servidor. Lo que no se manda se conserva, salvo que cambie el domicilio al que correspondia el
 * punto. Las direcciones anteriores a esta regla no se tocan, pero no sirven para envios hasta completarlas.
 *
 * <ul>
 *   <li>Provincia y pais: ausentes se conservan; en blanco se borran.</li>
 *   <li>Punto nuevo confirmado: reemplaza al anterior. El mismo punto conserva su fecha original.</li>
 *   <li>Sin punto y {@code locationConfirmed = false}: se quita.</li>
 *   <li>Sin punto y sin indicacion: se conserva, salvo que cambie calle, numero, ciudad, codigo postal, provincia o
 *       pais (mayusculas y espacios no cuentan).</li>
 * </ul>
 */
public final class AddressLocationRules {

    public static final String COUNTRY = "AR";
    public static final String ONLY_ARGENTINA = "Solo realizamos envíos dentro de Argentina.";
    public static final String LOCATION_REQUIRED = "Marcá el domicilio en el mapa y confirmá la ubicación.";
    public static final String OUTSIDE_ARGENTINA = "El punto marcado está fuera de Argentina. Marcá otro en el mapa.";
    public static final String NOT_DELIVERABLE =
            "La dirección elegida no tiene una ubicación confirmada en Argentina. Editala en Mi perfil antes de pedir el envío.";

    private static final int COORDINATE_DECIMALS = 6;

    private AddressLocationRules() {
    }

    /** Si se puede enviar a la direccion: en Argentina y con un punto confirmado. */
    public static boolean isDeliverable(AddressEntity address) {
        return COUNTRY.equalsIgnoreCase(address.getCountryCode())
                && address.getLatitude() != null
                && address.getLongitude() != null
                && address.getLocationConfirmedAt() != null
                && ArgentinaTerritory.contains(address.getLatitude(), address.getLongitude());
    }

    /** Rechaza otros paises y combinaciones incompletas ANTES de tocar nada. */
    static void validate(AddressRequestDTO dto) {
        boolean latitude = dto.getLatitude() != null;
        boolean longitude = dto.getLongitude() != null;

        String country = dto.getCountryCode() == null ? null : dto.getCountryCode().trim();
        if (country != null && !country.isEmpty() && !COUNTRY.equalsIgnoreCase(country)) {
            throw new BadRequestException(ONLY_ARGENTINA);
        }
        if (latitude != longitude) {
            throw new BadRequestException("La latitud y la longitud se envían juntas.");
        }
        if (latitude && !Boolean.TRUE.equals(dto.getLocationConfirmed())) {
            throw new BadRequestException("Hay que confirmar la ubicación para guardarla.");
        }
        if (!latitude && Boolean.TRUE.equals(dto.getLocationConfirmed())) {
            throw new BadRequestException("Para confirmar la ubicación hacen falta la latitud y la longitud.");
        }
        // El pais declarado no alcanza: el punto tiene que estar en el territorio.
        if (latitude && !ArgentinaTerritory.contains(dto.getLatitude(), dto.getLongitude())) {
            throw new BadRequestException(OUTSIDE_ARGENTINA);
        }
    }

    /**
     * Copia el pedido sobre la direccion (nueva o existente). El dueno nunca se toca.
     *
     * @param now momento de la confirmacion, si se guarda un punto nuevo
     * @throws BadRequestException si el resultado no queda en Argentina con un punto confirmado; quien llama no debe
     *                             guardar la direccion (la transaccion se revierte)
     */
    static void apply(AddressEntity address, AddressRequestDTO dto, LocalDateTime now) {
        validate(dto);

        String previousText = locationText(address);

        address.setStreet(dto.getStreet());
        address.setStreetNumber(dto.getStreetNumber());
        address.setFloor(dto.getFloor());
        address.setApartmentNumber(dto.getApartmentNumber());
        address.setCity(dto.getCity());
        address.setZipCode(dto.getZipCode());

        if (dto.getProvince() != null) {
            address.setProvince(blankToNull(dto.getProvince()));
        }
        if (dto.getCountryCode() != null) {
            String code = blankToNull(dto.getCountryCode());
            address.setCountryCode(code == null ? null : code.toUpperCase(Locale.ROOT));
        }

        if (dto.getLatitude() != null) {
            confirm(address, round(dto.getLatitude()), round(dto.getLongitude()), now);
        } else if (Boolean.FALSE.equals(dto.getLocationConfirmed())
                || !Objects.equals(previousText, locationText(address))) {
            clearLocation(address);
        }

        // Se controla el RESULTADO: asi editar piso o departamento no obliga a reenviar el punto.
        if (!COUNTRY.equals(address.getCountryCode())) {
            throw new BadRequestException(ONLY_ARGENTINA);
        }
        if (!isDeliverable(address)) {
            throw new BadRequestException(LOCATION_REQUIRED);
        }
    }

    private static void confirm(AddressEntity address, BigDecimal latitude, BigDecimal longitude, LocalDateTime now) {
        boolean samePoint = address.getLocationConfirmedAt() != null
                && address.getLatitude().compareTo(latitude) == 0
                && address.getLongitude().compareTo(longitude) == 0;

        if (!samePoint) {
            address.setLatitude(latitude);
            address.setLongitude(longitude);
            // La base guarda microsegundos: se trunca para que la respuesta coincida con lo que se lee despues.
            address.setLocationConfirmedAt(now.truncatedTo(ChronoUnit.MICROS));
        }
    }

    private static void clearLocation(AddressEntity address) {
        address.setLatitude(null);
        address.setLongitude(null);
        address.setLocationConfirmedAt(null);
    }

    private static BigDecimal round(BigDecimal coordinate) {
        return coordinate.setScale(COORDINATE_DECIMALS, RoundingMode.HALF_UP);
    }

    /** Lo que determina donde queda el domicilio (piso y departamento no cambian el punto). */
    private static String locationText(AddressEntity address) {
        return String.join("|",
                normalize(address.getStreet()),
                normalize(address.getStreetNumber()),
                normalize(address.getCity()),
                normalize(address.getZipCode()),
                normalize(address.getProvince()),
                normalize(address.getCountryCode()));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static String blankToNull(String value) {
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
