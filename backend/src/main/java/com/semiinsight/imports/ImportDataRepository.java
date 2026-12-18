package com.semiinsight.imports;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** PostgreSQL writes for imported lots / wafers / test_results, plus the lookups the import needs. */
@Repository
public class ImportDataRepository {

    public record Product(long id, String code, int gridX, int gridY) {
    }

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate named;

    public ImportDataRepository(JdbcClient jdbc, NamedParameterJdbcTemplate named) {
        this.jdbc = jdbc;
        this.named = named;
    }

    /** Product code -> id and die grid. Sent to the data-service so it can range-check coordinates. */
    public Map<String, Product> productCatalog() {
        Map<String, Product> products = new LinkedHashMap<>();
        jdbc.sql("SELECT id, product_code, die_grid_x, die_grid_y FROM products ORDER BY id")
                .query((rs, i) -> new Product(rs.getLong("id"), rs.getString("product_code"),
                        rs.getInt("die_grid_x"), rs.getInt("die_grid_y")))
                .list()
                .forEach(p -> products.put(p.code(), p));
        return products;
    }

    public boolean lotCodeExists(String lotCode) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM lots WHERE lot_code = :code)")
                .param("code", lotCode)
                .query(Boolean.class)
                .single();
    }

    public long insertLot(String lotCode, long productId, long importJobId, Instant testedAt) {
        return jdbc.sql("""
                INSERT INTO lots (lot_code, product_id, import_job_id, tested_at)
                VALUES (:code, :productId, :jobId, :testedAt)
                RETURNING id
                """)
                .param("code", lotCode)
                .param("productId", productId)
                .param("jobId", importJobId)
                .param("testedAt", Timestamp.from(testedAt))
                .query(Long.class)
                .single();
    }

    /** Inserts one wafer per wafer number; returns wafer_no -> wafer id. */
    public Map<Integer, Long> insertWafers(long lotId, Map<Integer, Instant> testedAtByWaferNo) {
        Map<Integer, Long> ids = new TreeMap<>();
        testedAtByWaferNo.forEach((waferNo, testedAt) -> ids.put(waferNo, jdbc.sql("""
                        INSERT INTO wafers (lot_id, wafer_no, tested_at) VALUES (:lotId, :waferNo, :testedAt)
                        RETURNING id
                        """)
                .param("lotId", lotId)
                .param("waferNo", waferNo)
                .param("testedAt", Timestamp.from(testedAt))
                .query(Long.class)
                .single()));
        return ids;
    }

    public void insertTestResults(Map<Integer, Long> waferIds, List<EtlResult.Row> rows) {
        SqlParameterSource[] batch = rows.stream()
                .map(r -> new MapSqlParameterSource()
                        .addValue("waferId", waferIds.get(r.waferNo()))
                        .addValue("x", r.dieX())
                        .addValue("y", r.dieY())
                        .addValue("binCode", r.binCode())
                        .addValue("binName", r.binName())
                        .addValue("passed", r.passed())
                        .addValue("testedAt", Timestamp.from(r.testedAt())))
                .toArray(SqlParameterSource[]::new);
        named.batchUpdate("""
                INSERT INTO test_results (wafer_id, die_x, die_y, bin_code, bin_name, passed, tested_at)
                VALUES (:waferId, :x, :y, :binCode, :binName, :passed, :testedAt)
                """, batch);
    }
}
