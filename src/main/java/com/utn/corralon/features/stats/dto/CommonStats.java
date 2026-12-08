package com.utn.corralon.features.stats.dto;

import com.utn.corralon.features.stats.period.StatsPeriod;
import com.utn.corralon.features.stats.period.StatsPeriodType;

import java.time.LocalDate;

/** Partes comunes de las respuestas de estadisticas. Sin importes. */
public final class CommonStats {

    private CommonStats() {
    }

    public record Period(StatsPeriodType type, LocalDate from, LocalDate to, long days,
                         LocalDate comparisonFrom, LocalDate comparisonTo, long comparisonDays, String timeZone) {

        public static Period of(StatsPeriod period) {
            return new Period(period.type(), period.from(), period.to(), period.days(), period.comparisonFrom(),
                    period.comparisonTo(), period.comparisonDays(), "America/Argentina/Buenos_Aires");
        }
    }

    /**
     * Calidad de las fechas de venta usadas. Las recuperadas de created_at son APROXIMADAS: no son aprobaciones
     * verificadas.
     */
    public record DateQuality(long sales, long approximateSales, boolean containsApproximateDates, String note) {

        private static final String NOTE = "Hay ventas con fecha APROXIMADA: se recuperó de la creación del pago y no es "
                + "una aprobación verificada.";

        public static DateQuality of(long sales, long approximate) {
            return new DateQuality(sales, approximate, approximate > 0, approximate > 0 ? NOTE : null);
        }
    }

    /** Cuantos dias del periodo tienen captura de inventario. Los dias sin captura no se reconstruyen. */
    public record SnapshotCoverage(long requestedDays, long capturedDays, long missingDays,
                                   LocalDate firstAvailableDate, boolean complete, String message) {
    }
}
