package com.utn.vinoteca.features.stats.service;

import com.utn.vinoteca.config.AppTime;
import com.utn.vinoteca.exception.ResourceNotFoundException;
import com.utn.vinoteca.features.stats.dto.CommonStats;
import com.utn.vinoteca.features.stats.dto.FinancialStats;
import com.utn.vinoteca.features.stats.dto.FinancialStats.CostBasis;
import com.utn.vinoteca.features.stats.period.StatsPeriod;
import com.utn.vinoteca.features.stats.repository.CommonStatsRepository;
import com.utn.vinoteca.features.stats.repository.FinancialStatsRepository;
import com.utn.vinoteca.features.stats.repository.FinancialStatsRepository.Amounts;
import com.utn.vinoteca.features.stats.repository.SaleDimension;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Estadisticas financieras. Cada origen de costo se calcula por separado y nunca se suman entre si. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FinancialStatsService {

    private static final int MAX_ROWS = 100;

    private final FinancialStatsRepository repository;
    private final CommonStatsRepository common;

    public enum ProfitabilityBy { PRODUCT, CATEGORY, SUPPLIER }

    public FinancialStats.Summary summary(StatsPeriod period) {
        FinancialStats.Totals current = totals(period.start(), period.end());
        FinancialStats.Totals previous = totals(period.comparisonStart(), period.comparisonEnd());
        return new FinancialStats.Summary(CommonStats.Period.of(period), current, previous,
                StatsMath.change(current.revenue(), previous.revenue()),
                StatsMath.change(current.averageTicket(), previous.averageTicket()),
                quality(period), common.dateQuality(period.comparisonStart(), period.comparisonEnd()));
    }

    private FinancialStats.Totals totals(LocalDateTime start, LocalDateTime end) {
        FinancialStatsRepository.Revenue revenue = repository.revenue(start, end);
        BigDecimal ticket = revenue.sales() == 0 ? null
                : revenue.revenue().divide(BigDecimal.valueOf(revenue.sales()), 2, RoundingMode.HALF_UP);
        return new FinancialStats.Totals(revenue.sales(), StatsMath.money(revenue.revenue()), ticket,
                StatsMath.money(revenue.discounts()), revenue.linesWithoutDiscountData(),
                groups(repository.byBasis(start, end), revenue.revenue()));
    }

    public FinancialStats.Profitability profitability(StatsPeriod period, ProfitabilityBy by, int limit) {
        List<Amounts> amounts = repository.byDimension(
                SaleDimension.valueOf(by.name()), period.start(), period.end());
        BigDecimal total = sum(amounts, Amounts::netSales);

        List<FinancialStats.ProfitabilityRow> rows = new ArrayList<>();
        FinancialStats.ProfitabilityRow unclassified = null;
        for (List<Amounts> group : grouped(amounts)) {
            Amounts first = group.get(0);
            BigDecimal netSales = sum(group, Amounts::netSales);
            FinancialStats.ProfitabilityRow row = new FinancialStats.ProfitabilityRow(first.id(),
                    first.groupKey() == null ? "Sin datos históricos" : first.name(),
                    group.stream().mapToLong(Amounts::units).sum(), StatsMath.money(netSales), groups(group, netSales));
            if (first.groupKey() == null) {
                unclassified = row;
            } else {
                rows.add(row);
            }
        }
        // Primero por ganancia con costo informado; a igualdad, por venta.
        rows.sort(Comparator.comparing((FinancialStats.ProfitabilityRow row) -> row.byCostBasis().get(0).grossProfit())
                .thenComparing(FinancialStats.ProfitabilityRow::netSales).reversed());

        String criterion = by == ProfitabilityBy.SUPPLIER
                ? "Proveedor principal del producto al momento de la venta (CURRENT). No es trazabilidad por lote."
                : "Datos guardados al momento de la venta.";
        return new FinancialStats.Profitability(CommonStats.Period.of(period), by.name(), criterion,
                StatsMath.money(total), rows.stream().limit(Math.max(1, Math.min(limit, MAX_ROWS))).toList(),
                unclassified, quality(period));
    }

    public FinancialStats.Promotions promotions(StatsPeriod period) {
        List<Amounts> amounts = repository.byPromotion(period.start(), period.end());
        List<FinancialStats.PromotionRow> rows = new ArrayList<>();
        for (List<Amounts> group : grouped(amounts)) {
            BigDecimal netSales = sum(group, Amounts::netSales);
            rows.add(new FinancialStats.PromotionRow(group.get(0).name(), group.get(0).campaign(),
                    group.stream().mapToLong(Amounts::units).sum(), StatsMath.money(netSales),
                    StatsMath.money(sum(group, Amounts::discount)), groups(group, netSales)));
        }
        rows.sort(Comparator.comparing(FinancialStats.PromotionRow::netSales).reversed());
        return new FinancialStats.Promotions(CommonStats.Period.of(period),
                StatsMath.money(sum(amounts, Amounts::netSales)), StatsMath.money(sum(amounts, Amounts::discount)),
                StatsMath.money(repository.salesWithoutPriceBreakdown(period.start(), period.end())), rows,
                quality(period));
    }

    public FinancialStats.InventoryValue inventoryValue() {
        List<FinancialStatsRepository.Inventory> all = repository.currentInventory();
        return new FinancialStats.InventoryValue(AppTime.now(),
                inventoryGroups(all.stream().filter(FinancialStatsRepository.Inventory::active)
                        .map(FinancialStatsRepository.Inventory::group).toList()),
                inventoryGroups(all.stream().filter(item -> !item.active())
                        .map(FinancialStatsRepository.Inventory::group).toList()));
    }

    public FinancialStats.InventoryHistory inventoryHistory(StatsPeriod period) {
        List<FinancialStats.InventoryPoint> points = repository.inventoryHistory(period.from(), period.to()).stream()
                .collect(Collectors.groupingBy(FinancialStatsRepository.InventoryDay::date, LinkedHashMap::new,
                        Collectors.toList()))
                .values().stream()
                .map(day -> new FinancialStats.InventoryPoint(day.get(0).date(), day.get(0).capturedAt(),
                        day.get(0).timing(),
                        inventoryGroups(day.stream().map(FinancialStatsRepository.InventoryDay::group).toList())))
                .toList();
        return new FinancialStats.InventoryHistory(CommonStats.Period.of(period), common.snapshotCoverage(period),
                points);
    }

    public FinancialStats.CostEvolution costEvolution(StatsPeriod period, UUID variantId) {
        FinancialStatsRepository.VariantCost variant = repository.variantCost(variantId).stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Product variant not found. ID: ", variantId));
        List<FinancialStats.CostPoint> points = repository.costPoints(variant.id(), period.start(), period.end());

        List<FinancialStats.CostPoint> purchases = points.stream().filter(FinancialStats.CostPoint::purchase).toList();
        long units = purchases.stream().mapToLong(FinancialStats.CostPoint::quantity).sum();
        BigDecimal amount = purchases.stream()
                .map(point -> point.unitCost().multiply(BigDecimal.valueOf(point.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal average = units == 0 ? null : amount.divide(BigDecimal.valueOf(units), 4, RoundingMode.HALF_UP);

        return new FinancialStats.CostEvolution(CommonStats.Period.of(period), variantId, variant.productName(),
                variant.attribute(), variant.initialCost(), variant.initialCostSource(), variant.averageCost(),
                variant.basis(),
                new FinancialStats.PurchaseTotals(purchases.size(), units, StatsMath.money(amount), average), points,
                points.isEmpty() ? "No hay movimientos con costo registrado en este período." : null);
    }

    // ------------------------------------------------------------------ comunes

    /** Los cuatro origenes siempre, en el orden de {@link CostBasis}. */
    private static List<FinancialStats.CostGroup> groups(List<Amounts> amounts, BigDecimal totalNetSales) {
        return Arrays.stream(CostBasis.values()).map(basis -> {
            List<Amounts> own = amounts.stream().filter(item -> item.basis() == basis).toList();
            BigDecimal netSales = sum(own, Amounts::netSales);
            BigDecimal cost = basis == CostBasis.MISSING ? null : sum(own, Amounts::cost);
            BigDecimal profit = cost == null ? null : netSales.subtract(cost);
            return new FinancialStats.CostGroup(basis, own.stream().mapToLong(Amounts::lines).sum(),
                    own.stream().mapToLong(Amounts::units).sum(), StatsMath.money(netSales), StatsMath.money(cost),
                    StatsMath.money(profit), StatsMath.percent(profit, netSales),
                    StatsMath.percent(netSales, totalNetSales));
        }).toList();
    }

    private static List<FinancialStats.InventoryGroup> inventoryGroups(List<FinancialStats.InventoryGroup> found) {
        Map<CostBasis, FinancialStats.InventoryGroup> byBasis = found.stream()
                .collect(Collectors.toMap(FinancialStats.InventoryGroup::basis, Function.identity()));
        return Arrays.stream(CostBasis.values()).map(basis -> {
            FinancialStats.InventoryGroup group = byBasis.get(basis);
            BigDecimal costValue = basis == CostBasis.MISSING ? null
                    : group == null ? BigDecimal.ZERO : group.costValue();
            return new FinancialStats.InventoryGroup(basis, group == null ? 0 : group.variants(),
                    group == null ? 0 : group.units(), StatsMath.money(costValue),
                    StatsMath.money(group == null ? BigDecimal.ZERO : group.saleValue()));
        }).toList();
    }

    private static List<List<Amounts>> grouped(List<Amounts> amounts) {
        Map<String, List<Amounts>> byKey = new LinkedHashMap<>();
        amounts.forEach(item -> byKey.computeIfAbsent(item.groupKey(), key -> new ArrayList<>()).add(item));
        return new ArrayList<>(byKey.values());
    }

    private static BigDecimal sum(List<Amounts> amounts, Function<Amounts, BigDecimal> field) {
        return amounts.stream().map(field).filter(Objects::nonNull).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private CommonStats.DateQuality quality(StatsPeriod period) {
        return common.dateQuality(period.start(), period.end());
    }
}
