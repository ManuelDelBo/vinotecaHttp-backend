package com.utn.corralon.features.stats.period;

import com.utn.corralon.config.AppTime;
import com.utn.corralon.exception.BadRequestException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Traduce el filtro pedido en fechas, con "hoy" en Argentina. */
@Component
public class StatsPeriodResolver {

    private final Clock clock;

    public StatsPeriodResolver(@Qualifier(AppTime.ARGENTINA_CLOCK) Clock clock) {
        this.clock = clock;
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(AppTime.ARGENTINA));
    }

    public StatsPeriod resolve(StatsPeriodType requested, LocalDate from, LocalDate to) {
        StatsPeriodType type = requested != null ? requested : StatsPeriodType.CURRENT_MONTH;
        if (type != StatsPeriodType.CUSTOM && (from != null || to != null)) {
            throw new BadRequestException("Las fechas 'from' y 'to' solo se usan con period=CUSTOM.");
        }
        LocalDate today = today();

        return switch (type) {
            case LAST_7_DAYS -> preceding(type, today.minusDays(6), today);
            case LAST_30_DAYS -> preceding(type, today.minusDays(29), today);
            case LAST_90_DAYS -> preceding(type, today.minusDays(89), today);
            // minusMonths/minusYears ajustan al ultimo dia si el mes anterior es mas corto (31/3 -> 28 o 29/2).
            case CURRENT_MONTH -> new StatsPeriod(type, today.withDayOfMonth(1), today,
                    today.withDayOfMonth(1).minusMonths(1), today.minusMonths(1));
            case CURRENT_YEAR -> new StatsPeriod(type, today.withDayOfYear(1), today,
                    today.withDayOfYear(1).minusYears(1), today.minusYears(1));
            case PREVIOUS_YEAR -> {
                LocalDate first = today.withDayOfYear(1).minusYears(1);
                yield new StatsPeriod(type, first, today.withDayOfYear(1).minusDays(1),
                        first.minusYears(1), first.minusDays(1));
            }
            case CUSTOM -> custom(from, to, today);
        };
    }

    private StatsPeriod custom(LocalDate from, LocalDate to, LocalDate today) {
        if (from == null || to == null) {
            throw new BadRequestException("Con period=CUSTOM hay que informar 'from' y 'to' (AAAA-MM-DD).");
        }
        if (from.isAfter(to)) {
            throw new BadRequestException("La fecha 'from' no puede ser posterior a 'to'.");
        }
        if (to.isAfter(today)) {
            throw new BadRequestException("El rango no puede incluir fechas futuras.");
        }
        if (!to.isBefore(from.plusYears(2))) {
            throw new BadRequestException("El rango no puede superar los 2 años.");
        }
        return preceding(StatsPeriodType.CUSTOM, from, to);
    }

    /** Compara con el periodo inmediatamente anterior de igual duracion. */
    private static StatsPeriod preceding(StatsPeriodType type, LocalDate from, LocalDate to) {
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        return new StatsPeriod(type, from, to, from.minusDays(days), from.minusDays(1));
    }
}
