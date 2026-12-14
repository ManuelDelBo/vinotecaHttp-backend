package com.utn.vinoteca.features.stats.repository;

import com.utn.vinoteca.features.stats.dto.FinancialStats;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static com.utn.vinoteca.features.stats.repository.CommonStatsRepository.range;

/** Consultas financieras (importes y costos). Solo las usa el servicio financiero. */
@Repository
public class FinancialStatsRepository {

    private static final String LINE_BASIS = CostBasisSql.of("i.unit_cost", "i.unit_cost_source");

    private static final String AMOUNTS = "COUNT(*) AS line_count, SUM(i.quantity) AS units, "
            + "SUM(i.subtotal) AS net_sales, SUM(i.unit_cost * i.quantity) AS cost, "
            + "COALESCE(SUM(i.discount_amount), 0) AS discount";

    private final NamedParameterJdbcTemplate jdbc;

    public FinancialStatsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Un grupo (producto, categoria, promocion...) y un origen de costo. */
    public record Amounts(String groupKey, UUID id, String name, String campaign, FinancialStats.CostBasis basis,
                          long lines, long units, BigDecimal netSales, BigDecimal cost, BigDecimal discount) {
    }

    public List<Amounts> byBasis(LocalDateTime start, LocalDateTime end) {
        return jdbc.query("SELECT " + LINE_BASIS + " AS basis, " + AMOUNTS + " " + SalesSql.LINES
                + SalesSql.LINES_FILTER + "GROUP BY basis", range(start, end),
                (rs, n) -> amounts(rs, null, null, null, null));
    }

    public List<Amounts> byDimension(SaleDimension dimension, LocalDateTime start, LocalDateTime end) {
        String sql = "SELECT " + dimension.columns() + ", " + LINE_BASIS + " AS basis, " + AMOUNTS + " "
                + SalesSql.LINES + dimension.join + " " + SalesSql.LINES_FILTER + "GROUP BY group_key, basis";
        return jdbc.query(sql, range(start, end), (rs, n) -> amounts(rs, rs.getString("group_key"),
                OperationalStatsRepository.uuid(rs, "id"), rs.getString("name"), null));
    }

    public List<Amounts> byPromotion(LocalDateTime start, LocalDateTime end) {
        String sql = "SELECT COALESCE(CONCAT('i', i.promotion_id), CONCAT('n', i.promotion_name_snapshot)) AS group_key, "
                + "SUBSTRING_INDEX(GROUP_CONCAT(i.promotion_name_snapshot ORDER BY pm.approved_at DESC SEPARATOR '\\n'), "
                + "'\\n', 1) AS name, MAX(i.campaign_name_snapshot) AS campaign, " + LINE_BASIS + " AS basis, "
                + AMOUNTS + " " + SalesSql.LINES + SalesSql.LINES_FILTER + "AND i.price_source = 'PROMOTION' "
                + "GROUP BY group_key, basis";
        return jdbc.query(sql, range(start, end), (rs, n) -> amounts(rs, rs.getString("group_key"), null,
                rs.getString("name"), rs.getString("campaign")));
    }

    public record Revenue(long sales, BigDecimal revenue, BigDecimal discounts, long linesWithoutDiscountData) {
    }

    public Revenue revenue(LocalDateTime start, LocalDateTime end) {
        return jdbc.queryForObject("SELECT COUNT(DISTINCT o.id) AS sales, COALESCE(SUM(i.subtotal), 0) AS revenue, "
                        + "COALESCE(SUM(i.discount_amount), 0) AS discounts, "
                        + "COALESCE(SUM(i.price_source IS NULL), 0) AS unknown_lines "
                        + SalesSql.LINES + SalesSql.LINES_FILTER, range(start, end),
                (rs, n) -> new Revenue(rs.getLong("sales"), rs.getBigDecimal("revenue"),
                        rs.getBigDecimal("discounts"), rs.getLong("unknown_lines")));
    }

    public BigDecimal salesWithoutPriceBreakdown(LocalDateTime start, LocalDateTime end) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(IF(i.price_source IS NULL, i.subtotal, 0)), 0) "
                + SalesSql.LINES + SalesSql.LINES_FILTER, range(start, end), BigDecimal.class);
    }

    // ------------------------------------------------------------------ inventario

    public record Inventory(boolean active, FinancialStats.InventoryGroup group) {
    }

    public List<Inventory> currentInventory() {
        String sql = "SELECT (v.active AND p.active) AS is_active, " + CostBasisSql.of("v.average_cost", "v.cost_source")
                + " AS basis, COUNT(*) AS variants, SUM(v.stock) AS units, SUM(v.stock * v.average_cost) AS cost_value, "
                + "SUM(v.stock * v.price) AS sale_value FROM product_variants v JOIN products p ON p.id = v.product_id "
                + "GROUP BY is_active, basis";
        return jdbc.query(sql, new MapSqlParameterSource(),
                (rs, n) -> new Inventory(rs.getBoolean("is_active"), inventoryGroup(rs)));
    }

    public record InventoryDay(LocalDate date, LocalDateTime capturedAt, String timing,
                               FinancialStats.InventoryGroup group) {
    }

    /** Capturas de las variantes activas en cada fecha. */
    public List<InventoryDay> inventoryHistory(LocalDate from, LocalDate to) {
        String sql = "SELECT s.snapshot_date, MIN(s.captured_at) AS captured_at, MAX(r.timing) AS timing, "
                + CostBasisSql.of("s.average_cost", "s.cost_source") + " AS basis, COUNT(*) AS variants, "
                + "SUM(s.stock) AS units, SUM(s.cost_value) AS cost_value, SUM(s.sale_value) AS sale_value "
                + "FROM inventory_snapshots s LEFT JOIN product_variants v ON v.id = s.variant_id "
                + "JOIN inventory_snapshot_runs r ON r.snapshot_date = s.snapshot_date AND r.status = 'SUCCESS' "
                + "WHERE s.variant_active = 1 AND s.snapshot_date BETWEEN :from AND :to "
                + "GROUP BY s.snapshot_date, basis ORDER BY s.snapshot_date";
        return jdbc.query(sql, new MapSqlParameterSource("from", from).addValue("to", to),
                (rs, n) -> new InventoryDay(rs.getObject("snapshot_date", LocalDate.class),
                        rs.getObject("captured_at", LocalDateTime.class), rs.getString("timing"), inventoryGroup(rs)));
    }

    // ------------------------------------------------------------------ costos de compra

    public record VariantCost(long id, String productName, String attribute, BigDecimal initialCost,
                              String initialCostSource, BigDecimal averageCost, FinancialStats.CostBasis basis) {
    }

    public List<VariantCost> variantCost(UUID variantId) {
        String sql = "SELECT v.id, p.name, v.attribute, v.initial_cost, v.initial_cost_source, v.average_cost, "
                + CostBasisSql.of("v.average_cost", "v.cost_source") + " AS basis "
                + "FROM product_variants v JOIN products p ON p.id = v.product_id WHERE v.external_id = UUID_TO_BIN(:id)";
        return jdbc.query(sql, new MapSqlParameterSource("id", variantId.toString()),
                (rs, n) -> new VariantCost(rs.getLong("id"), rs.getString("name"), rs.getString("attribute"),
                        rs.getBigDecimal("initial_cost"), rs.getString("initial_cost_source"),
                        rs.getBigDecimal("average_cost"), FinancialStats.CostBasis.valueOf(rs.getString("basis"))));
    }

    public List<FinancialStats.CostPoint> costPoints(long variant, LocalDateTime start, LocalDateTime end) {
        String sql = "SELECT m.movement_date, m.stock_movement_type, m.received_on, m.quantity, m.unit_cost, "
                + "m.average_cost_after, s.name AS supplier FROM stock_movements m "
                + "LEFT JOIN suppliers s ON s.id = m.supplier_id "
                + "WHERE m.variant_id = :variant AND m.average_cost_after IS NOT NULL "
                + "AND m.movement_date >= :start AND m.movement_date < :end ORDER BY m.movement_date, m.id";
        return jdbc.query(sql, range(start, end).addValue("variant", variant),
                (rs, n) -> new FinancialStats.CostPoint(rs.getObject("movement_date", LocalDateTime.class),
                        rs.getString("stock_movement_type"), rs.getObject("received_on") != null,
                        rs.getObject("received_on", LocalDate.class), rs.getInt("quantity"),
                        rs.getBigDecimal("unit_cost"), rs.getBigDecimal("average_cost_after"),
                        rs.getString("supplier")));
    }

    private static Amounts amounts(ResultSet rs, String key, UUID id, String name, String campaign)
            throws SQLException {
        return new Amounts(key, id, name, campaign, FinancialStats.CostBasis.valueOf(rs.getString("basis")),
                rs.getLong("line_count"), rs.getLong("units"), rs.getBigDecimal("net_sales"), rs.getBigDecimal("cost"),
                rs.getBigDecimal("discount"));
    }

    private static FinancialStats.InventoryGroup inventoryGroup(ResultSet rs) throws SQLException {
        return new FinancialStats.InventoryGroup(FinancialStats.CostBasis.valueOf(rs.getString("basis")),
                rs.getLong("variants"), rs.getLong("units"), rs.getBigDecimal("cost_value"),
                rs.getBigDecimal("sale_value"));
    }
}
