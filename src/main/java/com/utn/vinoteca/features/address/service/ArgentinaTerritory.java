package com.utn.vinoteca.features.address.service;

import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Si un punto cae en territorio argentino, sin consultar a ningun proveedor. Usa el contorno de
 * {@code geo/argentina.txt} (continente, Tierra del Fuego, Malvinas, Georgias y Sandwich del Sur; no la Antartida) y
 * acepta ademas lo que este a menos de {@value #TOLERANCE_KM} km de ese contorno.
 *
 * <p>Es una aproximacion: el margen evita rechazar costas y pueblos de frontera, y por lo mismo acepta puntos
 * extranjeros pegados al limite (por ejemplo Villazon, frente a La Quiaca).
 */
final class ArgentinaTerritory {

    static final double TOLERANCE_KM = 2.0;
    private static final double KM_PER_DEGREE_LATITUDE = 110.57;
    private static final double KM_PER_DEGREE_LONGITUDE_AT_EQUATOR = 111.32;

    private static final List<double[][]> RINGS = load();

    private ArgentinaTerritory() {
    }

    static boolean contains(BigDecimal latitude, BigDecimal longitude) {
        double lat = latitude.doubleValue();
        double lon = longitude.doubleValue();

        return RINGS.stream().anyMatch(ring -> inside(ring, lat, lon))
                || RINGS.stream().anyMatch(ring -> near(ring, lat, lon));
    }

    /** Cantidad de cruces de una semirrecta hacia el este: impar = adentro. */
    private static boolean inside(double[][] ring, double lat, double lon) {
        boolean odd = false;

        for (int i = 1; i < ring.length; i++) {
            double[] a = ring[i - 1];
            double[] b = ring[i];
            if ((a[1] > lat) != (b[1] > lat) && lon < a[0] + (lat - a[1]) / (b[1] - a[1]) * (b[0] - a[0])) {
                odd = !odd;
            }
        }

        return odd;
    }

    /** Distancia a cada tramo del contorno, proyectando alrededor del punto (valido para distancias cortas). */
    private static boolean near(double[][] ring, double lat, double lon) {
        double kmX = KM_PER_DEGREE_LONGITUDE_AT_EQUATOR * Math.cos(Math.toRadians(lat));

        for (int i = 1; i < ring.length; i++) {
            double ax = (ring[i - 1][0] - lon) * kmX;
            double ay = (ring[i - 1][1] - lat) * KM_PER_DEGREE_LATITUDE;
            double dx = (ring[i][0] - ring[i - 1][0]) * kmX;
            double dy = (ring[i][1] - ring[i - 1][1]) * KM_PER_DEGREE_LATITUDE;
            double length = dx * dx + dy * dy;
            double t = length == 0 ? 0 : Math.max(0, Math.min(1, -(ax * dx + ay * dy) / length));

            if (Math.hypot(ax + t * dx, ay + t * dy) <= TOLERANCE_KM) {
                return true;
            }
        }

        return false;
    }

    /** Un poligono por linea, con pares "longitud latitud" separados por comas. */
    private static List<double[][]> load() {
        try (var stream = new ClassPathResource("geo/argentina.txt").getInputStream()) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .filter(line -> !line.isBlank() && !line.startsWith("#"))
                    .map(line -> java.util.Arrays.stream(line.split(","))
                            .map(pair -> pair.trim().split(" "))
                            .map(pair -> new double[]{Double.parseDouble(pair[0]), Double.parseDouble(pair[1])})
                            .toArray(double[][]::new))
                    .toList();
        } catch (IOException ex) {
            throw new UncheckedIOException("No se pudo leer geo/argentina.txt", ex);
        }
    }
}
