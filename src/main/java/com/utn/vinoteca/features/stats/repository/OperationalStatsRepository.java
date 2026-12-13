package com.utn.vinoteca.features.stats.repository;

import com.utn.vinoteca.features.stats.dto.OperationalStats;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static com.utn.vinoteca.features.stats.repository.CommonStatsRepository.range;

/** Consultas operativas: solo cantidades. Ninguna lee precios, importes ni costos. */
@Repository
public class OperationalStatsRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public OperationalStatsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public OperationalStats.Totals totals(LocalDateTime start, LocalDateTime end) {
        OperationalStats.OrderCounts orders = jdbc.queryForObject("""
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(status = 'PAID'), 0) AS paid,
                       COALESCE(SUM(status = 'PENDING_PAYMENT'), 0) AS pending,
                       COALESCE(SUM(status = 'CANCELLED'), 0) AS cancelled
                  FROM orders WHERE created_at >= :start AND created_at < :end
                """, range(start, end), (rs, n) -> new OperationalStats.OrderCounts(rs.getLong("total"),
                rs.getLong("paid"), rs.getLong("pending"), rs.getLong("cancelled")));
        long[] sales = jdbc.queryForObject(
                "SELECT COUNT(*) AS sales, COUNT(DISTINCT o.user_id) AS buyers " + SalesSql.SALES, range(start, end),
                (rs, n) -> new long[]{rs.getLong("sales"), rs.getLong("buyers")});
        Long units = jdbc.queryForObject("SELECT COALESCE(SUM(i.quantity), 0) " + SalesSql.LINES + SalesSql.LINES_FILTER,
                range(start, end), Long.class);
        return new OperationalStats.Totals(sales[0], units, sales[1], orders);
    }

    public record DaySales(LocalDate date, long sales, long units, long approximateSales) {
    }

    /** Solo los dias con ventas. */
    public List<DaySales> salesByDay(LocalDateTime start, LocalDateTime end) {
        String sql = "SELECT DATE(pm.approved_at) AS day, COUNT(*) AS sales, COALESCE(SUM(l.units), 0) AS units, "
                + "SUM(" + SalesSql.APPROXIMATE + ") AS approximate "
                + "FROM payments pm JOIN orders o ON o.id = pm.order_id "
                + "LEFT JOIN (SELECT order_id, SUM(quantity) AS units FROM order_items GROUP BY order_id) l "
                + "ON l.order_id = o.id " + SalesSql.LINES_FILTER + "GROUP BY day ORDER BY day";
        return jdbc.query(sql, range(start, end), (rs, n) -> new DaySales(rs.getObject("day", LocalDate.class),
                rs.getLong("sales"), rs.getLong("units"), rs.getLong("approximate")));
    }

    /** Fila con id y nombre null y unclassified = true: unidades sin el dato historico. */
    public record Ranked(boolean unclassified, OperationalStats.RankingRow row) {
    }

    public List<Ranked> ranking(SaleDimension dimension, LocalDateTime start, LocalDateTime end) {
        String sql = "SELECT " + dimension.columns() + ", SUM(i.quantity) AS units, COUNT(DISTINCT o.id) AS sales "
                + SalesSql.LINES + dimension.join + " " + SalesSql.LINES_FILTER
                + "GROUP BY group_key ORDER BY units DESC, sales DESC, name";
        return jdbc.query(sql, range(start, end), (rs, n) -> new Ranked(rs.getString("group_key") == null,
                new OperationalStats.RankingRow(uuid(rs, "id"), rs.getString("name"), rs.getLong("units"),
                        rs.getLong("sales"))));
    }

    public List<OperationalStats.CustomerRow> customers(LocalDateTime start, LocalDateTime end, int limit) {
        String sql = "SELECT BIN_TO_UUID(u.external_id) AS id, u.name, u.last_name, "
                + "u.email LIKE '%@deleted.invalid' AS anonymized, "
                + "COUNT(*) AS purchases, SUM(l.units) AS units, MAX(pm.approved_at) AS last_purchase, "
                + "SUBSTRING_INDEX(GROUP_CONCAT(" + SalesSql.APPROXIMATE + " ORDER BY pm.approved_at DESC), ',', 1) "
                + "AS last_approximate "
                + "FROM payments pm JOIN orders o ON o.id = pm.order_id JOIN users u ON u.id = o.user_id "
                + "JOIN (SELECT order_id, SUM(quantity) AS units FROM order_items GROUP BY order_id) l "
                + "ON l.order_id = o.id "
                + SalesSql.LINES_FILTER
                + "GROUP BY u.id ORDER BY purchases DESC, units DESC, u.id LIMIT :limit";
        return jdbc.query(sql, range(start, end).addValue("limit", limit), (rs, n) -> {
            boolean anonymized = rs.getBoolean("anonymized");
            return new OperationalStats.CustomerRow(uuid(rs, "id"),
                    anonymized ? "Cliente anonimizado" : rs.getString("name"),
                    anonymized ? null : rs.getString("last_name"), rs.getLong("purchases"), rs.getLong("units"),
                    rs.getObject("last_purchase", LocalDateTime.class).toLocalDate(),
                    rs.getInt("last_approximate") == 1);
        });
    }

    public long repeatBuyers(LocalDateTime start, LocalDateTime end) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT o.user_id " + SalesSql.SALES
                + "GROUP BY o.user_id HAVING COUNT(*) > 1) r", range(start, end), Long.class);
    }

    public List<OperationalStats.PromotionRow> promotions(LocalDateTime start, LocalDateTime end) {
        String sql = "SELECT COALESCE(CONCAT('i', i.promotion_id), CONCAT('n', i.promotion_name_snapshot)) AS group_key, "
                + "SUBSTRING_INDEX(GROUP_CONCAT(i.promotion_name_snapshot ORDER BY pm.approved_at DESC SEPARATOR '\\n'), "
                + "'\\n', 1) AS name, MAX(i.campaign_name_snapshot) AS campaign, "
                + "COUNT(DISTINCT o.id) AS sales, SUM(i.quantity) AS units "
                + SalesSql.LINES + SalesSql.LINES_FILTER + "AND i.price_source = 'PROMOTION' "
                + "GROUP BY group_key ORDER BY units DESC, name";
        return jdbc.query(sql, range(start, end), (rs, n) -> new OperationalStats.PromotionRow(rs.getString("name"),
                rs.getString("campaign"), rs.getLong("sales"), rs.getLong("units")));
    }

    /** [unidades totales, con promocion, sin desglose (no se sabe)]. */
    public long[] promotionUnits(LocalDateTime start, LocalDateTime end) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(i.quantity), 0), "
                        + "COALESCE(SUM(IF(i.price_source = 'PROMOTION', i.quantity, 0)), 0), "
                        + "COALESCE(SUM(IF(i.price_source IS NULL, i.quantity, 0)), 0) "
                        + SalesSql.LINES + SalesSql.LINES_FILTER, range(start, end),
                (rs, n) -> new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3)});
    }

    // ------------------------------------------------------------------ stock

    private static final String VARIANTS = " FROM product_variants v JOIN products p ON p.id = v.product_id ";

    private static final String VARIANT_COLUMNS = "SELECT BIN_TO_UUID(v.external_id) AS variant_id, "
            + "BIN_TO_UUID(p.external_id) AS product_id, p.name AS product_name, v.attribute, v.stock, "
            + "p.active AS product_active";

    public long countLowStock(int threshold) {
        return jdbc.queryForObject("SELECT COUNT(*)" + VARIANTS + "WHERE v.active = 1 AND v.stock <= :threshold",
                new MapSqlParameterSource("threshold", threshold), Long.class);
    }

    public List<OperationalStats.LowStockRow> lowStock(int threshold, int limit, long offset) {
        return jdbc.query(VARIANT_COLUMNS + VARIANTS + "WHERE v.active = 1 AND v.stock <= :threshold "
                        + "ORDER BY v.stock, p.name, v.attribute, v.id LIMIT :limit OFFSET :offset",
                new MapSqlParameterSource("threshold", threshold).addValue("limit", limit).addValue("offset", offset),
                (rs, n) -> new OperationalStats.LowStockRow(uuid(rs, "variant_id"), uuid(rs, "product_id"),
                        rs.getString("product_name"), rs.getString("attribute"), rs.getInt("stock"),
                        rs.getBoolean("product_active")));
    }

    private static final String IDLE_FILTER = """
            WHERE v.active = 1 AND p.active = 1 AND v.stock > 0
              AND (v.created_at IS NULL OR v.created_at < :since)
              AND NOT EXISTS (SELECT 1 FROM order_items i
                                JOIN orders o ON o.id = i.order_id
                                JOIN payments pm ON pm.order_id = o.id
                               WHERE i.product_variant_id = v.id AND o.status = 'PAID' AND pm.status = 'APPROVED'
                                 AND pm.approved_at >= :since)
            """;

    public long countIdle(LocalDateTime since) {
        return jdbc.queryForObject("SELECT COUNT(*)" + VARIANTS + IDLE_FILTER,
                new MapSqlParameterSource("since", since), Long.class);
    }

    public List<OperationalStats.IdleRow> idle(LocalDateTime since, int limit, long offset) {
        String lastSale = "LEFT JOIN (SELECT i.product_variant_id AS variant, MAX(pm.approved_at) AS last_sale, "
                + "SUBSTRING_INDEX(GROUP_CONCAT(" + SalesSql.APPROXIMATE + " ORDER BY pm.approved_at DESC), ',', 1) "
                + "AS approximate FROM order_items i JOIN orders o ON o.id = i.order_id "
                + "JOIN payments pm ON pm.order_id = o.id WHERE o.status = 'PAID' AND pm.status = 'APPROVED' "
                + "GROUP BY i.product_variant_id) s ON s.variant = v.id ";
        return jdbc.query(VARIANT_COLUMNS + ", s.last_sale, s.approximate, v.created_at IS NOT NULL AS age_known"
                        + VARIANTS + lastSale + IDLE_FILTER
                        + "ORDER BY s.last_sale IS NOT NULL, s.last_sale, v.stock DESC, v.id LIMIT :limit OFFSET :offset",
                new MapSqlParameterSource("since", since).addValue("limit", limit).addValue("offset", offset),
                (rs, n) -> {
                    LocalDateTime last = rs.getObject("last_sale", LocalDateTime.class);
                    return new OperationalStats.IdleRow(uuid(rs, "variant_id"), uuid(rs, "product_id"),
                            rs.getString("product_name"), rs.getString("attribute"), rs.getInt("stock"),
                            last == null ? null : last.toLocalDate(), last != null && rs.getInt("approximate") == 1,
                            rs.getBoolean("age_known"));
                });
    }

    public List<OperationalStats.StockPoint> stockHistory(LocalDate from, LocalDate to, UUID variantId) {
        String sql = "SELECT s.snapshot_date, SUM(IF(s.variant_active, s.stock, 0)) AS active_units, "
                + "SUM(s.stock) AS total_units, SUM(s.stock > 0) AS with_stock, MIN(s.captured_at) AS captured_at, "
                + "MAX(r.timing) AS timing FROM inventory_snapshots s "
                + "JOIN inventory_snapshot_runs r ON r.snapshot_date = s.snapshot_date AND r.status = 'SUCCESS' "
                + (variantId == null ? "" : "JOIN product_variants v ON v.id = s.variant_id "
                + "AND v.external_id = UUID_TO_BIN(:variant) ")
                + "WHERE s.snapshot_date BETWEEN :from AND :to GROUP BY s.snapshot_date ORDER BY s.snapshot_date";
        MapSqlParameterSource params = new MapSqlParameterSource("from", from).addValue("to", to)
                .addValue("variant", variantId == null ? null : variantId.toString());
        return jdbc.query(sql, params, (rs, n) -> new OperationalStats.StockPoint(
                rs.getObject("snapshot_date", LocalDate.class), rs.getLong("active_units"), rs.getLong("total_units"),
                rs.getLong("with_stock"), rs.getObject("captured_at", LocalDateTime.class), rs.getString("timing")));
    }

    static UUID uuid(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        return value == null ? null : UUID.fromString(value);
    }
}
