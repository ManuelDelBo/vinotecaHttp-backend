package com.utn.corralon.features.address.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Validacion geografica local: ciudades argentinas (incluidas costas y fronteras) contra lugares de otros paises. */
class ArgentinaTerritoryTest {

    private static boolean contains(String latitude, String longitude) {
        return ArgentinaTerritory.contains(new BigDecimal(latitude), new BigDecimal(longitude));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "Mar del Plata, -38.0023, -57.5575",
            "Escollera de Mar del Plata, -38.0405, -57.5320",
            "Buenos Aires (Obelisco), -34.6037, -58.3816",
            "Costanera de Puerto Madero, -34.6158, -58.3550",
            "Cordoba, -31.4201, -64.1888",
            "Mendoza, -32.8895, -68.8458",
            "Salta, -24.7821, -65.4232",
            "La Quiaca, -22.1045, -65.5933",
            "Salvador Mazza, -22.0505, -63.6915",
            "Clorinda, -25.2848, -57.7185",
            "Puerto Iguazu, -25.5991, -54.5736",
            "Bernardo de Irigoyen, -26.2553, -53.6486",
            "Posadas, -27.3621, -55.8960",
            "Paso de los Libres, -29.7125, -57.0877",
            "Concordia, -31.3929, -58.0209",
            "Colon (Entre Rios), -32.2230, -58.1440",
            "Delta del Tigre, -34.4260, -58.5796",
            "Isla Martin Garcia, -34.1820, -58.2500",
            "San Clemente del Tuyu, -36.3569, -56.7235",
            "Bariloche, -41.1335, -71.3103",
            "El Chalten, -49.3315, -72.8860",
            "Puerto Piramides, -42.5730, -64.2830",
            "Comodoro Rivadavia, -45.8656, -67.4822",
            "Rio Gallegos, -51.6230, -69.2168",
            "Rio Grande, -53.7877, -67.7095",
            "Ushuaia, -54.8019, -68.3030",
            "Puerto Argentino (Malvinas), -51.6938, -57.8570",
            "Grytviken (Georgias del Sur), -54.2810, -36.5090"
    })
    void argentinePlacesAreAccepted(String place, String latitude, String longitude) {
        assertThat(contains(latitude, longitude)).as(place).isTrue();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "Montevideo (UY), -34.9011, -56.1645",
            "Colonia del Sacramento (UY), -34.4710, -57.8440",
            "Paysandu (UY), -32.3171, -58.0807",
            "Tarija (BO), -21.5355, -64.7296",
            "La Paz (BO), -16.4897, -68.1193",
            "Santiago (CL), -33.4489, -70.6693",
            "Puerto Montt (CL), -41.4693, -72.9424",
            "Punta Arenas (CL), -53.1638, -70.9171",
            "Puerto Williams (CL), -54.9333, -67.6167",
            "Asuncion (PY), -25.2637, -57.5759",
            "Encarnacion (PY), -27.3306, -55.8667",
            "Foz do Iguacu (BR), -25.5469, -54.5882",
            "Porto Alegre (BR), -30.0346, -51.2177",
            "Madrid, 40.4168, -3.7038",
            "Atlantico abierto, -45, -50",
            "Cero, 0, 0",
            "Latitud y longitud invertidas, -57.5575, -38.0023"
    })
    void placesOutsideArgentinaAreRejected(String place, String latitude, String longitude) {
        assertThat(contains(latitude, longitude)).as(place).isFalse();
    }
}
