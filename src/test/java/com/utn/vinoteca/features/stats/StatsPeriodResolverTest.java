package com.utn.vinoteca.features.stats;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.BadRequestException;
import com.utn.vinoteca.features.stats.period.StatsPeriod;
import com.utn.vinoteca.features.stats.period.StatsPeriodResolver;
import com.utn.vinoteca.features.stats.period.StatsPeriodType;
import com.utn.vinoteca.features.stats.service.StatsMath;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static com.utn.vinoteca.features.stats.period.StatsPeriodType.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StatsPeriodResolverTest {

    private static StatsPeriodResolver on(String date) {
        return new StatsPeriodResolver(Clock.fixed(
                LocalDate.parse(date).atTime(12, 0).atZone(AppTime.ARGENTINA).toInstant(), ZoneOffset.UTC));
    }

    private static void check(StatsPeriod period, String from, String to, String previousFrom, String previousTo) {
        assertThat(period.from()).isEqualTo(from);
        assertThat(period.to()).isEqualTo(to);
        assertThat(period.comparisonFrom()).isEqualTo(previousFrom);
        assertThat(period.comparisonTo()).isEqualTo(previousTo);
    }

    @Test
    void defaultIsCurrentMonthAgainstTheSameDaysOfThePreviousOne() {
        StatsPeriod period = on("2026-12-08").resolve(null, null, null);

        assertThat(period.type()).isEqualTo(CURRENT_MONTH);
        check(period, "2026-12-01", "2026-12-08", "2026-11-01", "2026-11-08");
        assertThat(period.end()).isEqualTo("2026-12-09T00:00:00");
    }

    @Test
    void shorterPreviousMonthsAndLeapYears() {
        check(on("2026-03-31").resolve(CURRENT_MONTH, null, null), "2026-03-01", "2026-03-31", "2026-02-01", "2026-02-28");
        check(on("2028-03-30").resolve(CURRENT_MONTH, null, null), "2028-03-01", "2028-03-30", "2028-02-01", "2028-02-29");
        check(on("2026-01-15").resolve(CURRENT_MONTH, null, null), "2026-01-01", "2026-01-15", "2025-12-01", "2025-12-15");
        check(on("2028-02-29").resolve(CURRENT_YEAR, null, null), "2028-01-01", "2028-02-29", "2027-01-01", "2027-02-28");
        StatsPeriod previousYear = on("2029-05-01").resolve(PREVIOUS_YEAR, null, null);
        check(previousYear, "2028-01-01", "2028-12-31", "2027-01-01", "2027-12-31");
        assertThat(previousYear.days()).isEqualTo(366);
        assertThat(previousYear.comparisonDays()).isEqualTo(365);
    }

    @Test
    void lastDaysAndCustomCompareWithTheImmediatelyPrecedingPeriod() {
        StatsPeriodResolver resolver = on("2027-01-03");

        check(resolver.resolve(LAST_7_DAYS, null, null), "2026-12-28", "2027-01-03", "2026-12-21", "2026-12-27");
        check(resolver.resolve(LAST_30_DAYS, null, null), "2026-12-05", "2027-01-03", "2026-11-05", "2026-12-04");
        assertThat(resolver.resolve(LAST_90_DAYS, null, null).comparisonDays()).isEqualTo(90);
        check(resolver.resolve(CUSTOM, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 10)),
                "2026-03-01", "2026-03-10", "2026-02-19", "2026-02-28");
    }

    @Test
    void todayIsTheArgentineDate() {
        // 01:00 UTC del 1/1 todavia es 31/12 en Argentina.
        StatsPeriodResolver resolver = new StatsPeriodResolver(
                Clock.fixed(Instant.parse("2027-01-01T01:00:00Z"), ZoneOffset.UTC));

        assertThat(resolver.today()).isEqualTo("2026-12-31");
    }

    @Test
    void invalidRanges() {
        StatsPeriodResolver resolver = on("2026-12-08");
        LocalDate today = LocalDate.of(2026, 12, 8);

        rejected(resolver, CUSTOM, null, null, "from");
        rejected(resolver, CUSTOM, today, null, "from");
        rejected(resolver, CUSTOM, today, today.minusDays(1), "posterior");
        rejected(resolver, CUSTOM, today, today.plusDays(1), "futuras");
        rejected(resolver, CUSTOM, today.minusYears(2), today, "2 años");
        rejected(resolver, LAST_7_DAYS, today, today, "CUSTOM");
        assertThat(resolver.resolve(CUSTOM, today.minusYears(2).plusDays(1), today).days()).isEqualTo(730);
        assertThat(resolver.resolve(CUSTOM, today, today).days()).isEqualTo(1);
    }

    @Test
    void percentagesHaveNoValueWithoutABase() {
        assertThat(StatsMath.change(5, 0)).isNull();
        assertThat(StatsMath.change(3, 2)).isEqualByComparingTo("50");
        assertThat(StatsMath.change(0, 4)).isEqualByComparingTo("-100");
        assertThat(StatsMath.percent(BigDecimal.ONE, BigDecimal.valueOf(3))).isEqualByComparingTo("33.33");
        assertThat(StatsMath.percent(null, BigDecimal.ONE)).isNull();
    }

    private static void rejected(StatsPeriodResolver resolver, StatsPeriodType type, LocalDate from, LocalDate to,
                                 String message) {
        assertThatThrownBy(() -> resolver.resolve(type, from, to))
                .isInstanceOf(BadRequestException.class).hasMessageContaining(message);
    }
}
