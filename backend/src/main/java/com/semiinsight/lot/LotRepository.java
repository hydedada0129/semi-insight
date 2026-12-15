package com.semiinsight.lot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class LotRepository {

    private final JdbcClient jdbc;

    public LotRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<LotSummary> findAllWithWafers() {
        Map<Long, LotSummary> lots = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT l.id AS lot_id, l.lot_code, p.product_code, l.tested_at,
                       w.id AS wafer_id, w.wafer_no
                FROM lots l
                JOIN products p ON p.id = l.product_id
                LEFT JOIN wafers w ON w.lot_id = l.id
                ORDER BY l.tested_at, l.id, w.wafer_no
                """)
                .query(rs -> {
                    long lotId = rs.getLong("lot_id");
                    LotSummary lot = lots.get(lotId);
                    if (lot == null) {
                        lot = new LotSummary(lotId, rs.getString("lot_code"), rs.getString("product_code"),
                                rs.getTimestamp("tested_at").toInstant(), new ArrayList<>());
                        lots.put(lotId, lot);
                    }
                    long waferId = rs.getLong("wafer_id");
                    if (!rs.wasNull()) {
                        lot.wafers().add(new LotSummary.WaferRef(waferId, rs.getInt("wafer_no")));
                    }
                });
        return List.copyOf(lots.values());
    }
}
