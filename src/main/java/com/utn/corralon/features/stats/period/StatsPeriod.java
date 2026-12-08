package com.utn.corralon.features.stats.period;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

/** Periodo consultado y el periodo con el que se compara. Las fechas incluyen ambos extremos (hora de Argentina). */
public record StatsPeriod(StatsPeriodType type, LocalDate from, LocalDate to,
                          LocalDate comparisonFrom, LocalDate comparisonTo) {

    public long days() {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    public long comparisonDays() {
        return ChronoUnit.DAYS.between(comparisonFrom, comparisonTo) + 1;
    }

    /** Limite inferior inclusivo para consultar columnas DATETIME. */
    public LocalDateTime start() {
        return from.atStartOfDay();
    }

    /** Limite superior exclusivo. */
    public LocalDateTime end() {
        return to.plusDays(1).atStartOfDay();
    }

    public LocalDateTime comparisonStart() {
        return comparisonFrom.atStartOfDay();
    }

    public LocalDateTime comparisonEnd() {
        return comparisonTo.plusDays(1).atStartOfDay();
    }
}
