package com.utn.corralon.features.stats.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Respuestas financieras (PROFITABILITY_READ: solo administrador). Importes con IVA. La ganancia es COMERCIAL BRUTA
 * (venta neta de descuentos menos costo historico): no es ganancia neta ni utilidad contable. Los resultados con costo
 * informado, estimado, no verificable y faltante van SEPARADOS y no se suman.
 */
public final class FinancialStats {

    private FinancialStats() {
    }

    public enum CostBasis {
        INFORMED,
        ESTIMATED,
        UNVERIFIABLE,
        MISSING
    }

    /** En MISSING: cost, grossProfit y marginPercent son null. salesSharePercent: cobertura sobre la facturacion. */
    public record CostGroup(CostBasis basis, long lines, long units, BigDecimal netSales, BigDecimal cost,
                            BigDecimal grossProfit, BigDecimal marginPercent, BigDecimal salesSharePercent) {
    }

    /** discounts suma solo las lineas con desglose; linesWithoutDiscountData no informan descuento. */
    public record Totals(long sales, BigDecimal revenue, BigDecimal averageTicket, BigDecimal discounts,
                         long linesWithoutDiscountData, List<CostGroup> byCostBasis) {
    }

    public record Summary(CommonStats.Period period, Totals current, Totals previous, BigDecimal revenueChangePercent,
                          BigDecimal averageTicketChangePercent, CommonStats.DateQuality dateQuality,
                          CommonStats.DateQuality comparisonDateQuality) {
    }

    public record ProfitabilityRow(UUID id, String name, long units, BigDecimal netSales,
                                   List<CostGroup> byCostBasis) {
    }

    /** unclassified: ventas sin el dato historico de esa dimension (null si no hay). */
    public record Profitability(CommonStats.Period period, String by, String criterion, BigDecimal totalNetSales,
                                List<ProfitabilityRow> rows, ProfitabilityRow unclassified,
                                CommonStats.DateQuality dateQuality) {
    }

    public record PromotionRow(String name, String campaignName, long units, BigDecimal netSales, BigDecimal discount,
                               List<CostGroup> byCostBasis) {
    }

    public record Promotions(CommonStats.Period period, BigDecimal promotionNetSales, BigDecimal promotionDiscount,
                             BigDecimal unknownPromotionNetSales, List<PromotionRow> rows,
                             CommonStats.DateQuality dateQuality) {
    }

    /** costValue null en MISSING. saleValue: stock por precio de venta de lista (valor potencial). */
    public record InventoryGroup(CostBasis basis, long variants, long units, BigDecimal costValue,
                                 BigDecimal saleValue) {
    }

    public record InventoryValue(LocalDateTime asOf, List<InventoryGroup> activeVariants,
                                 List<InventoryGroup> inactiveVariants) {
    }

    public record InventoryPoint(LocalDate date, LocalDateTime capturedAt, String timing,
                                 List<InventoryGroup> byCostBasis) {
    }

    public record InventoryHistory(CommonStats.Period period, CommonStats.SnapshotCoverage coverage,
                                   List<InventoryPoint> points) {
    }

    /** type: tipo de movimiento. purchase: es una compra registrada con su fecha de recepcion. */
    public record CostPoint(LocalDateTime date, String type, boolean purchase, LocalDate receivedOn, int quantity,
                            BigDecimal unitCost, BigDecimal averageCostAfter, String supplierName) {
    }

    public record PurchaseTotals(long purchases, long units, BigDecimal amount, BigDecimal averageUnitCost) {
    }

    public record CostEvolution(CommonStats.Period period, UUID variantId, String productName, String attribute,
                                BigDecimal initialCost, String initialCostSource, BigDecimal currentAverageCost,
                                CostBasis currentCostBasis, PurchaseTotals periodPurchases, List<CostPoint> points,
                                String note) {
    }
}
