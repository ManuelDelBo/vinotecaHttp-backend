package com.utn.vinoteca.features.promotion.dto;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class PromotionStatusTest {

    private static final LocalDateTime START = LocalDateTime.of(2026, 12, 1, 0, 0);
    private static final LocalDateTime END = LocalDateTime.of(2026, 12, 8, 0, 0);

    @Test
    void inactive_whateverTheDates() {
        assertThat(PromotionStatus.of(false, START, END, START.plusDays(1))).isEqualTo(PromotionStatus.INACTIVE);
    }

    @Test
    void scheduled_beforeTheStart() {
        assertThat(PromotionStatus.of(true, START, END, START.minusNanos(1))).isEqualTo(PromotionStatus.SCHEDULED);
    }

    @Test
    void startIsInclusive() {
        assertThat(PromotionStatus.of(true, START, END, START)).isEqualTo(PromotionStatus.ACTIVE);
    }

    @Test
    void endIsExclusive() {
        assertThat(PromotionStatus.of(true, START, END, END.minusNanos(1))).isEqualTo(PromotionStatus.ACTIVE);
        assertThat(PromotionStatus.of(true, START, END, END)).isEqualTo(PromotionStatus.EXPIRED);
    }
}
