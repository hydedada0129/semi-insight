package com.semiinsight.dashboard;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/**
 * End-to-end through controller, service, repository and the real PostgreSQL seed
 * (docker compose). Skipped unless SEMIINSIGHT_DB_TESTS=true, so `mvn test` still
 * works without a database. Expected numbers come from db/postgres/init/02-seed.sql.
 */
@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "SEMIINSIGHT_DB_TESTS", matches = "true")
class DashboardSeedIntegrationTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void lotsListsAllEightLotsWithThreeWafersEach() throws Exception {
        mvc.perform(get("/api/lots"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(8)))
                .andExpect(jsonPath("$[4].lotCode").value("LOT-2611-05"))
                .andExpect(jsonPath("$[*].wafers", everyItem(hasSize(3))));
    }

    @Test
    void yieldTrendOverAllLotsHasEightDailyPointsWithTheLot05Drop() throws Exception {
        mvc.perform(get("/api/dashboard/yield-trend"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(8)))
                .andExpect(jsonPath("$[0].date").value("2026-11-02"))
                .andExpect(jsonPath("$[0].yield").value(92.95))
                .andExpect(jsonPath("$[4].date").value("2026-11-10"))
                .andExpect(jsonPath("$[4].yield").value(75.43));
    }

    @Test
    void yieldTrendFiltersByLotAndInclusiveDateRange() throws Exception {
        mvc.perform(get("/api/dashboard/yield-trend").param("lotId", "5"))
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].totalDies").value(468))
                .andExpect(jsonPath("$[0].passedDies").value(353));

        mvc.perform(get("/api/dashboard/yield-trend").param("from", "2026-11-04").param("to", "2026-11-08"))
                .andExpect(jsonPath("$[*].date").value(org.hamcrest.Matchers.contains(
                        "2026-11-04", "2026-11-06", "2026-11-08")));
    }

    @Test
    void yieldTrendErrorAndEmptyAreDistinct() throws Exception {
        mvc.perform(get("/api/dashboard/yield-trend").param("from", "2026-11-10").param("to", "2026-11-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_DATE_RANGE"));

        mvc.perform(get("/api/dashboard/yield-trend").param("from", "2027-01-01").param("to", "2027-01-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void binParetoForAnomalyLotIsLedByEdgeDefect() throws Exception {
        mvc.perform(get("/api/dashboard/bin-pareto").param("lotId", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalFailures").value(115))
                .andExpect(jsonPath("$.items", hasSize(6)))
                .andExpect(jsonPath("$.items[0].binName").value("EDGE_DEFECT"))
                .andExpect(jsonPath("$.items[0].count").value(74))
                .andExpect(jsonPath("$.items[0].percent").value(64.35))
                .andExpect(jsonPath("$.items[1].cumulativePercent").value(80.00))
                .andExpect(jsonPath("$.items[5].cumulativePercent").value(100.00));
    }

    @Test
    void binParetoOverAllLotsCountsEveryFailure() throws Exception {
        mvc.perform(get("/api/dashboard/bin-pareto"))
                .andExpect(jsonPath("$.lotId").doesNotExist())
                .andExpect(jsonPath("$.totalFailures").value(338))
                .andExpect(jsonPath("$.items[0].binName").value("EDGE_DEFECT"))
                .andExpect(jsonPath("$.items[0].count").value(94));
    }

    @Test
    void waferMapReturnsEveryDieOfTheWafer() throws Exception {
        mvc.perform(get("/api/dashboard/wafer-map").param("waferId", "13"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lotCode").value("LOT-2611-05"))
                .andExpect(jsonPath("$.gridX").value(14))
                .andExpect(jsonPath("$.totalDies").value(156))
                .andExpect(jsonPath("$.passedDies").value(118))
                .andExpect(jsonPath("$.yield").value(75.64))
                .andExpect(jsonPath("$.dies", hasSize(156)))
                .andExpect(jsonPath("$.dies[?(@.binName == 'EDGE_DEFECT')]", hasSize(greaterThan(20))));
    }

    @Test
    void unknownIdsAre404() throws Exception {
        mvc.perform(get("/api/dashboard/bin-pareto").param("lotId", "999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("LOT_NOT_FOUND"));
        mvc.perform(get("/api/dashboard/wafer-map").param("waferId", "999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("WAFER_NOT_FOUND"));
    }
}
