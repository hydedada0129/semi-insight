package com.semiinsight.dashboard;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.semiinsight.common.error.ApiException;

/** Web-layer tests: parameter validation and error mapping. The service is mocked. */
@WebMvcTest(DashboardController.class)
class DashboardControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DashboardService service;

    @Test
    void fromAfterToIs400AndNeverReachesService() throws Exception {
        mvc.perform(get("/api/dashboard/yield-trend").param("from", "2026-11-10").param("to", "2026-11-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("INVALID_DATE_RANGE"))
                .andExpect(jsonPath("$.path").value("/api/dashboard/yield-trend"));
        verifyNoInteractions(service);
    }

    @Test
    void sameFromAndToIsAllowed() throws Exception {
        LocalDate day = LocalDate.parse("2026-11-10");
        when(service.yieldTrend(null, new DateRange(day, day))).thenReturn(List.of());

        mvc.perform(get("/api/dashboard/yield-trend").param("from", "2026-11-10").param("to", "2026-11-10"))
                .andExpect(status().isOk());
    }

    @Test
    void noDataIs200WithEmptyArray() throws Exception {
        when(service.yieldTrend(any(), any())).thenReturn(List.of());

        mvc.perform(get("/api/dashboard/yield-trend").param("from", "2027-01-01").param("to", "2027-01-31"))
                .andExpect(status().isOk())
                .andExpect(content().json("[]"));
    }

    @Test
    void malformedDateIs400InvalidDate() throws Exception {
        mvc.perform(get("/api/dashboard/yield-trend").param("from", "2026-13-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_DATE"));
    }

    @Test
    void nonNumericLotIdIs400InvalidParameter() throws Exception {
        mvc.perform(get("/api/dashboard/bin-pareto").param("lotId", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_PARAMETER"));
    }

    @Test
    void paretoAlsoRejectsInvalidRange() throws Exception {
        mvc.perform(get("/api/dashboard/bin-pareto").param("from", "2026-11-10").param("to", "2026-11-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_DATE_RANGE"));
        verifyNoInteractions(service);
    }

    @Test
    void missingWaferIdIs400() throws Exception {
        mvc.perform(get("/api/dashboard/wafer-map"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("MISSING_PARAMETER"));
    }

    @Test
    void serviceNotFoundIsMappedTo404() throws Exception {
        when(service.waferMap(eq(999L))).thenThrow(ApiException.waferNotFound(999L));

        mvc.perform(get("/api/dashboard/wafer-map").param("waferId", "999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("WAFER_NOT_FOUND"));
    }
}
