package com.utn.corralon.features.stats.repository;

import com.utn.corralon.features.stats.dto.CommonStats;
import com.utn.corralon.features.stats.period.StatsPeriod;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Repository
public class CommonStatsRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public CommonStatsRepository(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public static MapSqlParameterSource range(LocalDateTime start, LocalDateTime end) {
        return new MapSqlParameterSource().addValue("start", start).addValue("end", end);
    }

    public CommonStats.DateQuality dateQuality(LocalDateTime start, LocalDateTime end) {
        return jdbc.queryForObject("SELECT COUNT(*) AS sales, COALESCE(SUM(" + SalesSql.APPROXIMATE
                        + "), 0) AS approximate " + SalesSql.SALES, range(start, end),
                (rs, n) -> CommonStats.DateQuality.of(rs.getLong("sales"), rs.getLong("approximate")));
    }

    public CommonStats.SnapshotCoverage snapshotCoverage(StatsPeriod period) {
        LocalDate first = jdbc.queryForObject(
                "SELECT MIN(snapshot_date) FROM inventory_snapshot_runs WHERE status = 'SUCCESS'",
                new MapSqlParameterSource(), (rs, n) -> rs.getObject(1, LocalDate.class));
        Long captured = jdbc.queryForObject(
                "SELECT COUNT(*) FROM inventory_snapshot_runs WHERE status = 'SUCCESS' "
                        + "AND snapshot_date BETWEEN :from AND :to",
                new MapSqlParameterSource().addValue("from", period.from()).addValue("to", period.to()), Long.class);
        long days = period.days();
        long found = captured == null ? 0 : captured;

        String message = null;
        if (first == null) {
            message = "Todavía no hay capturas de inventario.";
        } else if (found == 0) {
            message = "No hay capturas de inventario en este período. Las capturas comienzan el " + first
                    + " y no se reconstruyen días anteriores.";
        } else if (found < days) {
            message = "Hay capturas para " + found + " de " + days + " días. Las capturas comienzan el " + first
                    + " y los días sin captura no se reconstruyen.";
        }
        return new CommonStats.SnapshotCoverage(days, found, days - found, first, found == days, message);
    }
}
