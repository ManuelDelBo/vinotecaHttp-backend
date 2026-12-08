package com.utn.corralon.features.stats.controller;

import com.utn.corralon.features.stats.dto.OperationalStats;
import com.utn.corralon.features.stats.service.OperationalStatsService;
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
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;

@RestController
@RequestMapping("/api/stats/operations")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('STATS_READ')")
@Tag(name = "Stats operations", description = "Estadisticas operativas (sin importes)")
public class OperationalStatsController {

    private final OperationalStatsService service;
    private final StatsPeriodResolver periods;

    @GetMapping("/summary")
    @Operation(summary = "Ventas, pedidos, unidades y compradores, con comparacion")
    public ResponseEntity<OperationalStats.Summary> summary(
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.summary(periods.resolve(period, from, to)));
    }

    @GetMapping("/sales-history")
    @Operation(summary = "Evolucion de ventas y unidades por dia, semana o mes")
    public ResponseEntity<OperationalStats.SalesHistory> salesHistory(
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.salesHistory(periods.resolve(period, from, to)));
    }

    @GetMapping("/top")
    @Operation(summary = "Mas vendidos por unidades")
    public ResponseEntity<OperationalStats.Ranking> top(
            @RequestParam(defaultValue = "PRODUCT") OperationalStatsService.RankingBy by,
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.ranking(periods.resolve(period, from, to), by, limit));
    }

    @GetMapping("/customers")
    @Operation(summary = "Compradores y clientes mas frecuentes")
    public ResponseEntity<OperationalStats.Customers> customers(
            @RequestParam(defaultValue = "10") int limit,
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.customers(periods.resolve(period, from, to), limit));
    }

    @GetMapping("/promotions")
    @Operation(summary = "Promociones usadas y unidades")
    public ResponseEntity<OperationalStats.Promotions> promotions(
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.promotions(periods.resolve(period, from, to)));
    }

    @GetMapping("/low-stock")
    @Operation(summary = "Variantes con stock bajo")
    public ResponseEntity<OperationalStats.LowStock> lowStock(@PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(service.lowStock(pageable));
    }

    @GetMapping("/idle-stock")
    @Operation(summary = "Stock sin ventas en 90 dias")
    public ResponseEntity<OperationalStats.IdleStock> idleStock(@PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(service.idleStock(pageable));
    }

    @GetMapping("/stock-history")
    @Operation(summary = "Evolucion de unidades segun las capturas diarias")
    public ResponseEntity<OperationalStats.StockHistory> stockHistory(
            @RequestParam(required = false) UUID variantId,
            @RequestParam(required = false) StatsPeriodType period,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ResponseEntity.ok(service.stockHistory(periods.resolve(period, from, to), variantId));
    }
}
