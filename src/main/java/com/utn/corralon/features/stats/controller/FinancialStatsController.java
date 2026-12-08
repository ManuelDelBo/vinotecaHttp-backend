package com.utn.corralon.features.stats.controller;

import com.utn.corralon.features.stats.dto.FinancialStats;
import com.utn.corralon.features.stats.service.FinancialStatsService;
import com.utn.corralon.features.stats.period.StatsPeriodResolver;
import com.utn.corralon.features.stats.period.StatsPeriodType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/stats/finance")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('PROFITABILITY_READ')")
@Tag(name = "Stats finance", description = "Estadisticas financieras (solo administradores)")
public class FinancialStatsController {

    private final FinancialStatsService service;
    private final StatsPeriodResolver periods;

    @GetMapping("/summary")
    @Operation(summary = "Facturacion y ganancia comercial bruta, con comparacion")
    public ResponseEntity<FinancialStats.Summary> summary(
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.summary(periods.resolve(period, from, to)));
    }

    @GetMapping("/profitability")
    @Operation(summary = "Rentabilidad por producto, categoria o proveedor")
    public ResponseEntity<FinancialStats.Profitability> profitability(
            @RequestParam(defaultValue = "PRODUCT") FinancialStatsService.ProfitabilityBy by,
            @RequestParam(defaultValue = "20") int limit,
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.profitability(periods.resolve(period, from, to), by, limit));
    }

    @GetMapping("/promotions")
    @Operation(summary = "Resultados de las promociones")
    public ResponseEntity<FinancialStats.Promotions> promotions(
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.promotions(periods.resolve(period, from, to)));
    }

    @GetMapping("/inventory-value")
    @Operation(summary = "Valorizacion actual del inventario")
    public ResponseEntity<FinancialStats.InventoryValue> inventoryValue() {
        return ResponseEntity.ok(service.inventoryValue());
    }

    @GetMapping("/inventory-history")
    @Operation(summary = "Valorizacion segun las capturas diarias")
    public ResponseEntity<FinancialStats.InventoryHistory> inventoryHistory(
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.inventoryHistory(periods.resolve(period, from, to)));
    }

    @GetMapping("/cost-evolution")
    @Operation(summary = "Costo promedio y compras de una variante")
    public ResponseEntity<FinancialStats.CostEvolution> costEvolution(
            @RequestParam UUID variantId,
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.costEvolution(periods.resolve(period, from, to), variantId));
    }
}
