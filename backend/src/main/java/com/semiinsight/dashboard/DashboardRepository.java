package com.semiinsight.dashboard;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.semiinsight.dashboard.DashboardDtos.Die;
import com.semiinsight.dashboard.DashboardRows.BinCount;
import com.semiinsight.dashboard.DashboardRows.DailyDieCount;
import com.semiinsight.dashboard.DashboardRows.WaferHeader;

/**
 * PostgreSQL queries for the dashboard. Returns raw counts and rows only;
 * every percentage (yield, Pareto share) is computed in DashboardService.
 */
@Repository
public class DashboardRepository {

    private final JdbcClient jdbc;

    public DashboardRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean lotExists(long lotId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM lots WHERE id = :id)")
                .param("id", lotId)
                .query(Boolean.class)
                .single();
    }

    /** Total and passing die counts per UTC test date, ascending by date. */
    public List<DailyDieCount> dailyDieCounts(Long lotId, DateRange range) {
        Filter f = Filter.of(lotId, range);
        return jdbc.sql("""
                SELECT (tr.tested_at AT TIME ZONE 'UTC')::date AS test_date,
                       count(*)                                 AS total_dies,
                       count(*) FILTER (WHERE tr.passed)        AS passed_dies
                FROM test_results tr
                JOIN wafers w ON w.id = tr.wafer_id
                """ + f.where() + """
                GROUP BY test_date
                ORDER BY test_date
                """)
                .params(f.params())
                .query((rs, i) -> new DailyDieCount(
                        rs.getObject("test_date", LocalDate.class),
                        rs.getLong("total_dies"),
                        rs.getLong("passed_dies")))
                .list();
    }

    /** Failing-die count per bin (unsorted; ranking is a service concern). */
    public List<BinCount> failureBinCounts(Long lotId, DateRange range) {
        Filter f = Filter.of(lotId, range);
        return jdbc.sql("""
                SELECT tr.bin_code, tr.bin_name, count(*) AS cnt
                FROM test_results tr
                JOIN wafers w ON w.id = tr.wafer_id
                """ + f.where() + " AND NOT tr.passed " + """
                GROUP BY tr.bin_code, tr.bin_name
                """)
                .params(f.params())
                .query((rs, i) -> new BinCount(rs.getInt("bin_code"), rs.getString("bin_name"), rs.getLong("cnt")))
                .list();
    }

    public Optional<WaferHeader> findWafer(long waferId) {
        return jdbc.sql("""
                SELECT w.id, w.lot_id, l.lot_code, w.wafer_no, p.die_grid_x, p.die_grid_y
                FROM wafers w
                JOIN lots l     ON l.id = w.lot_id
                JOIN products p ON p.id = l.product_id
                WHERE w.id = :id
                """)
                .param("id", waferId)
                .query((rs, i) -> new WaferHeader(rs.getLong("id"), rs.getLong("lot_id"), rs.getString("lot_code"),
                        rs.getInt("wafer_no"), rs.getInt("die_grid_x"), rs.getInt("die_grid_y")))
                .optional();
    }

    public List<Die> findDies(long waferId) {
        return jdbc.sql("""
                SELECT die_x, die_y, bin_code, bin_name, passed
                FROM test_results
                WHERE wafer_id = :id
                ORDER BY die_y, die_x
                """)
                .param("id", waferId)
                .query((rs, i) -> new Die(rs.getInt("die_x"), rs.getInt("die_y"), rs.getInt("bin_code"),
                        rs.getString("bin_name"), rs.getBoolean("passed")))
                .list();
    }

    /**
     * Optional lot / date filters as a WHERE clause. Only fixed SQL fragments are
     * concatenated; every value is a bound parameter.
     */
    private record Filter(String where, Map<String, Object> params) {

        static Filter of(Long lotId, DateRange range) {
            StringBuilder sql = new StringBuilder("WHERE TRUE");
            Map<String, Object> params = new HashMap<>();
            if (lotId != null) {
                sql.append(" AND w.lot_id = :lotId");
                params.put("lotId", lotId);
            }
            if (range.startInclusive() != null) {
                sql.append(" AND tr.tested_at >= :fromTs");
                params.put("fromTs", range.startInclusive());
            }
            if (range.endExclusive() != null) {
                sql.append(" AND tr.tested_at < :toTs");
                params.put("toTs", range.endExclusive());
            }
            return new Filter(sql.append('\n').toString(), params);
        }
    }
}
