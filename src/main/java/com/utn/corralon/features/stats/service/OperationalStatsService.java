package com.utn.corralon.features.stats.service;

import com.utn.corralon.features.stats.dto.CommonStats;
import com.utn.corralon.features.stats.dto.OperationalStats;
import com.utn.corralon.features.stats.period.StatsPeriod;
import com.utn.corralon.features.stats.period.StatsPeriodResolver;
import com.utn.corralon.features.stats.repository.CommonStatsRepository;
import com.utn.corralon.features.stats.repository.OperationalStatsRepository;
import com.utn.corralon.features.stats.repository.SaleDimension;
import com.utn.corralon.features.stockSettings.StockSettingsService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Estadisticas operativas. No depende de ninguna consulta ni DTO con importes. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OperationalStatsService {

    static final int IDLE_DAYS = 90;
    private static final int MAX_ROWS = 100;
    private static final LocalDateTime BEGINNING = LocalDate.of(1970, 1, 1).atStartOfDay();

    private final OperationalStatsRepository repository;
    private final CommonStatsRepository common;
    private final StatsPeriodResolver periods;
    private final StockSettingsService stockSettings;

    public enum RankingBy { PRODUCT, CATEGORY, BRAND }

    public OperationalStats.Summary summary(StatsPeriod period) {
        OperationalStats.Totals current = repository.totals(period.start(), period.end());
        OperationalStats.Totals previous = repository.totals(period.comparisonStart(), period.comparisonEnd());
        return new OperationalStats.Summary(CommonStats.Period.of(period), current, previous,
                new OperationalStats.Changes(
                        StatsMath.change(current.sales(), previous.sales()),
                        StatsMath.change(current.units(), previous.units()),
                        StatsMath.change(current.buyers(), previous.buyers()),
                        StatsMath.change(current.orders().total(), previous.orders().total())),
                quality(period), common.dateQuality(period.comparisonStart(), period.comparisonEnd()));
    }

    public OperationalStats.Ranking ranking(StatsPeriod period, RankingBy by, int limit) {
        List<OperationalStatsRepository.Ranked> all = repository.ranking(
                SaleDimension.valueOf(by.name()), period.start(), period.end());
        long total = all.stream().mapToLong(ranked -> ranked.row().units()).sum();
        long unclassified = all.stream().filter(OperationalStatsRepository.Ranked::unclassified)
                .mapToLong(ranked -> ranked.row().units()).sum();
        return new OperationalStats.Ranking(CommonStats.Period.of(period), by.name(), total, unclassified,
                all.stream().filter(ranked -> !ranked.unclassified()).limit(cap(limit))
                        .map(OperationalStatsRepository.Ranked::row).toList(),
                quality(period));
    }

    public OperationalStats.Customers customers(StatsPeriod period, int limit) {
        return new OperationalStats.Customers(CommonStats.Period.of(period),
                repository.totals(period.start(), period.end()).buyers(),
                repository.repeatBuyers(period.start(), period.end()),
                repository.customers(period.start(), period.end(), cap(limit)), quality(period));
    }

    public OperationalStats.Promotions promotions(StatsPeriod period) {
        long[] units = repository.promotionUnits(period.start(), period.end());
        return new OperationalStats.Promotions(CommonStats.Period.of(period), units[0], units[1], units[2],
                repository.promotions(period.start(), period.end()), quality(period));
    }

    /** Mismo criterio que la pantalla de stock: variantes activas con stock menor o igual al minimo. */
    public OperationalStats.LowStock lowStock(Pageable pageable) {
        int threshold = stockSettings.lowStockThreshold();
        long count = repository.countLowStock(threshold);
        int size = cap(pageable.getPageSize());
        return new OperationalStats.LowStock(threshold, count,
                repository.lowStock(threshold, size, (long) size * pageable.getPageNumber()),
                page(size, pageable.getPageNumber(), count));
    }

    public OperationalStats.IdleStock idleStock(Pageable pageable) {
        LocalDate today = periods.today();
        LocalDate since = today.minusDays(IDLE_DAYS);
        long count = repository.countIdle(since.atStartOfDay());
        int size = cap(pageable.getPageSize());
        return new OperationalStats.IdleStock(IDLE_DAYS, since, count,
                repository.idle(since.atStartOfDay(), size, (long) size * pageable.getPageNumber()),
                page(size, pageable.getPageNumber(), count),
                common.dateQuality(BEGINNING, today.plusDays(1).atStartOfDay()));
    }

    public OperationalStats.StockHistory stockHistory(StatsPeriod period, UUID variantId) {
        return new OperationalStats.StockHistory(CommonStats.Period.of(period), variantId,
                common.snapshotCoverage(period), repository.stockHistory(period.from(), period.to(), variantId));
    }

    private CommonStats.DateQuality quality(StatsPeriod period) {
        return common.dateQuality(period.start(), period.end());
    }

    private static int cap(int requested) {
        return Math.max(1, Math.min(requested, MAX_ROWS));
    }

    private static PagedModel.PageMetadata page(int size, int number, long total) {
        return new PagedModel.PageMetadata(size, number, total, (total + size - 1) / size);
    }
}
