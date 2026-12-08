package com.utn.corralon.features.stats.dto;

import org.springframework.data.web.PagedModel;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Respuestas operativas (STATS_READ: administrador y empleado). NO pueden contener importes, precios ni costos.
 * Los BigDecimal de este archivo son solo porcentajes de variacion de cantidades.
 */
public final class OperationalStats {

    private OperationalStats() {
    }

    public record OrderCounts(long total, long paid, long pendingPayment, long cancelled) {
    }

    /** sales: ventas aprobadas en el periodo. orders: pedidos CREADOS en el periodo, por estado actual. */
    public record Totals(long sales, long units, long buyers, OrderCounts orders) {
    }

    /** Variacion porcentual contra el periodo de comparacion; null si en ese periodo no hubo nada. */
    public record Changes(BigDecimal sales, BigDecimal units, BigDecimal buyers, BigDecimal orders) {
    }

    public record Summary(CommonStats.Period period, Totals current, Totals previous, Changes changePercent,
                          CommonStats.DateQuality dateQuality, CommonStats.DateQuality comparisonDateQuality) {
    }

    public enum Granularity { DAY, WEEK, MONTH }

    /** Tramo [from, to] recortado al periodo. Cero significa que no hubo ventas aprobadas en esas fechas. */
    public record SalesPoint(LocalDate from, LocalDate to, long sales, long units, long approximateSales) {
    }

    public record SalesHistory(CommonStats.Period period, Granularity granularity, List<SalesPoint> points,
                               CommonStats.DateQuality dateQuality) {
    }

    public record RankingRow(UUID id, String name, long units, long sales) {
    }

    /** unclassifiedUnits: unidades de lineas sin el dato historico (no se asignan con los datos actuales). */
    public record Ranking(CommonStats.Period period, String by, long totalUnits, long unclassifiedUnits,
                          List<RankingRow> rows, CommonStats.DateQuality dateQuality) {
    }

    public record CustomerRow(UUID customerId, String name, String lastName, long purchases, long units,
                              LocalDate lastPurchaseDate, boolean lastPurchaseDateApproximate) {
    }

    public record Customers(CommonStats.Period period, long buyers, long repeatBuyers, List<CustomerRow> rows,
                            CommonStats.DateQuality dateQuality) {
    }

    public record PromotionRow(String name, String campaignName, long sales, long units) {
    }

    /** unknownPromotionUnits: lineas sin desglose de precio; no se sabe si tuvieron promocion. */
    public record Promotions(CommonStats.Period period, long totalUnits, long promotionUnits,
                             long unknownPromotionUnits, List<PromotionRow> rows, CommonStats.DateQuality dateQuality) {
    }

    public record LowStockRow(UUID variantId, UUID productId, String productName, String attribute, int stock,
                              boolean productActive) {
    }

    public record LowStock(int lowStockThreshold, long count, List<LowStockRow> content, PagedModel.PageMetadata page) {
    }

    /** lastSaleDate null: nunca se vendio. ageKnown false: no se sabe cuando se dio de alta. */
    public record IdleRow(UUID variantId, UUID productId, String productName, String attribute, int stock,
                          LocalDate lastSaleDate, boolean lastSaleDateApproximate, boolean ageKnown) {
    }

    public record IdleStock(int idleDays, LocalDate withoutSalesSince, long count, List<IdleRow> content,
                            PagedModel.PageMetadata page, CommonStats.DateQuality dateQuality) {
    }

    public record StockPoint(LocalDate date, long activeUnits, long totalUnits, long variantsWithStock,
                             LocalDateTime capturedAt, String timing) {
    }

    public record StockHistory(CommonStats.Period period, UUID variantId, CommonStats.SnapshotCoverage coverage,
                               List<StockPoint> points) {
    }
}
