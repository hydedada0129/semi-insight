package com.semiinsight.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.semiinsight.imports.DataServiceClient.StructuralCsvException;

/**
 * Import flow against the real PostgreSQL and MongoDB (docker compose). The Python data-service
 * is replaced by a mock so each failure can be produced on purpose; the real Python path is
 * covered by data-service tests and scripts/smoke-import.sh. Every test uses a unique lot code
 * and removes what it created, so the seed data stays intact for the other integration tests.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "SEMIINSIGHT_DB_TESTS", matches = "true")
class ImportIntegrationTest {

    private static final Instant T0 = Instant.parse("2027-02-01T08:00:00Z");

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcClient jdbc;
    @Autowired
    private MongoTemplate mongo;
    @Autowired
    private ObjectMapper json;
    @MockitoBean
    private DataServiceClient dataService;

    private String lotCode;
    private final List<Long> jobIds = new ArrayList<>();

    @BeforeEach
    void newLotCode() {
        lotCode = "IT-" + UUID.randomUUID().toString().substring(0, 8);
    }

    @AfterEach
    void cleanUp() {
        jdbc.sql("DELETE FROM lots WHERE lot_code LIKE 'IT-%'").update();   // cascades to wafers, test_results
        for (long id : jobIds) {
            jdbc.sql("DELETE FROM import_jobs WHERE id = :id").param("id", id).update();
            for (String c : List.of(ImportAuditStore.RAW_LOGS, ImportAuditStore.EVENTS, ImportAuditStore.REJECTIONS)) {
                mongo.remove(Query.query(Criteria.where("importJobId").is(id)), c);
            }
        }
    }

    private EtlResult etl(List<EtlResult.Row> accepted, int rejectedRows) {
        List<EtlResult.Rejection> rejected = new ArrayList<>();
        for (int i = 0; i < rejectedRows; i++) {
            rejected.add(new EtlResult.Rejection(10 + i, "DUPLICATE_DIE", "duplicate", Map.of("die_x", "1")));
        }
        return new EtlResult(lotCode, "SI-PMIC-A1", accepted.size() + rejectedRows, accepted.size(), rejectedRows,
                accepted, rejected, Map.of());
    }

    private static List<EtlResult.Row> dies(int waferNo, int count) {
        List<EtlResult.Row> rows = new ArrayList<>();
        for (int x = 0; x < count; x++) {
            rows.add(new EtlResult.Row(waferNo, 4 + x, 7, x == 0 ? 2 : 1, x == 0 ? "OPEN" : "PASS", x != 0,
                    T0.plusSeconds(x)));
        }
        return rows;
    }

    private JsonNode upload(int expectedStatus) throws Exception {
        String body = mvc.perform(multipart("/api/imports")
                        .file(new MockMultipartFile("file", "it-upload.csv", "text/csv", "x".getBytes())))
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
        JsonNode node = json.readTree(body);
        JsonNode job = node.has("importJob") ? node.get("importJob") : node;
        jobIds.add(job.get("id").asLong());
        return node;
    }

    private long count(String sql) {
        return jdbc.sql(sql).param("code", lotCode).query(Long.class).single();
    }

    private long dieCount() {
        return count("""
                SELECT count(*) FROM test_results t JOIN wafers w ON w.id = t.wafer_id
                JOIN lots l ON l.id = w.lot_id WHERE l.lot_code = :code""");
    }

    @Test
    void partialImportWritesValidRowsAndStoresRejectionsInMongo() throws Exception {
        List<EtlResult.Row> rows = new ArrayList<>(dies(1, 3));
        rows.addAll(dies(2, 2));
        when(dataService.clean(any(), any(), any())).thenReturn(etl(rows, 2));

        JsonNode res = upload(201);

        assertThat(res.get("status").asText()).isEqualTo("COMPLETED_WITH_REJECTIONS");
        assertThat(res.get("acceptedRows").asInt()).isEqualTo(5);
        assertThat(res.get("rejectedRows").asInt()).isEqualTo(2);
        assertThat(res.get("rejectionSummary").get(0).get("count").asInt()).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM wafers w JOIN lots l ON l.id = w.lot_id WHERE l.lot_code = :code"))
                .isEqualTo(2);
        assertThat(dieCount()).isEqualTo(5);

        long jobId = res.get("id").asLong();
        Query byJob = Query.query(Criteria.where("importJobId").is(jobId));
        assertThat(mongo.count(byJob, ImportAuditStore.REJECTIONS)).isEqualTo(2);
        assertThat(mongo.findOne(byJob, Document.class, ImportAuditStore.REJECTIONS).getString("lotCode"))
                .isEqualTo(lotCode);
        assertThat(mongo.count(byJob, ImportAuditStore.RAW_LOGS)).isEqualTo(1);

        // the new lot is immediately visible to the dashboard API
        long lotId = res.get("lotId").asLong();
        mvc.perform(get("/api/dashboard/wafer-map").param("waferId",
                        String.valueOf(jdbc.sql("SELECT min(id) FROM wafers WHERE lot_id = :id").param("id", lotId)
                                .query(Long.class).single())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lotCode").value(lotCode))
                .andExpect(jsonPath("$.totalDies").value(3));
        mvc.perform(get("/api/imports/" + jobId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED_WITH_REJECTIONS"))
                .andExpect(jsonPath("$.rejections.length()").value(2))
                .andExpect(jsonPath("$.events[-1].stage").value("IMPORT_COMPLETED"));
    }

    @Test
    void structuralErrorIs400FailedAndLeavesNoLot() throws Exception {
        when(dataService.clean(any(), any(), any()))
                .thenThrow(new StructuralCsvException("MISSING_COLUMNS", "missing required columns: bin_code"));

        JsonNode res = upload(400);

        assertThat(res.get("error").asText()).isEqualTo("MISSING_COLUMNS");
        assertThat(res.get("importJob").get("status").asText()).isEqualTo("FAILED");
        assertThat(count("SELECT count(*) FROM lots WHERE lot_code = :code")).isZero();
    }

    @Test
    void secondUploadOfTheSameLotIs409AndDieCountIsUnchanged() throws Exception {
        when(dataService.clean(any(), any(), any())).thenReturn(etl(dies(1, 4), 0));
        assertThat(upload(201).get("status").asText()).isEqualTo("COMPLETED");
        assertThat(dieCount()).isEqualTo(4);

        JsonNode second = upload(409);

        assertThat(second.get("error").asText()).isEqualTo("LOT_ALREADY_EXISTS");
        assertThat(second.get("importJob").get("status").asText()).isEqualTo("FAILED");
        assertThat(dieCount()).isEqualTo(4);
    }

    @Test
    void databaseFailureMidTransactionRollsBackEverything() throws Exception {
        // wafer_no 30 violates the CHECK constraint on wafers AFTER the lot row was inserted.
        List<EtlResult.Row> rows = new ArrayList<>(dies(1, 3));
        rows.add(new EtlResult.Row(30, 5, 5, 1, "PASS", true, T0));
        when(dataService.clean(any(), any(), any())).thenReturn(etl(rows, 0));

        JsonNode res = upload(500);

        assertThat(res.get("error").asText()).isEqualTo("DB_WRITE_FAILED");
        assertThat(res.get("importJob").get("status").asText()).isEqualTo("FAILED");
        assertThat(count("SELECT count(*) FROM lots WHERE lot_code = :code")).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM wafers w LEFT JOIN lots l ON l.id = w.lot_id WHERE l.id IS NULL")
                .query(Long.class).single()).isZero();
    }
}
