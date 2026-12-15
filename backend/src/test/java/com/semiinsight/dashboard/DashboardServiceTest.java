package com.semiinsight.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.semiinsight.common.error.ApiException;
import com.semiinsight.dashboard.DashboardDtos.BinParetoResponse;
import com.semiinsight.dashboard.DashboardDtos.Die;
import com.semiinsight.dashboard.DashboardDtos.WaferMapResponse;
import com.semiinsight.dashboard.DashboardDtos.YieldPoint;
import com.semiinsight.dashboard.DashboardRows.BinCount;
import com.semiinsight.dashboard.DashboardRows.DailyDieCount;
import com.semiinsight.dashboard.DashboardRows.WaferHeader;

/** Unit tests for the calculation logic, with the repository mocked out. */
class DashboardServiceTest {

    private DashboardRepository repo;
    private DashboardService service;

    @BeforeEach
    void setUp() {
        repo = mock(DashboardRepository.class);
        service = new DashboardService(repo);
    }

    @Test
    void percentRoundsHalfUpToTwoDecimals() {
        assertThat(DashboardService.percent(353, 468)).isEqualByComparingTo("75.43");
        assertThat(DashboardService.percent(1, 8)).isEqualByComparingTo("12.50");   // exact .125 -> HALF_UP
        assertThat(DashboardService.percent(2, 3)).isEqualByComparingTo("66.67");
        assertThat(DashboardService.percent(0, 0)).isEqualByComparingTo("0.00");
    }

    @Test
    void yieldTrendComputesYieldPerDay() {
        when(repo.dailyDieCounts(null, DateRange.UNBOUNDED)).thenReturn(List.of(
                new DailyDieCount(LocalDate.parse("2026-11-02"), 468, 435),
                new DailyDieCount(LocalDate.parse("2026-11-10"), 468, 353)));

        List<YieldPoint> points = service.yieldTrend(null, DateRange.UNBOUNDED);

        assertThat(points).extracting(YieldPoint::yield)
                .containsExactly(new BigDecimal("92.95"), new BigDecimal("75.43"));
        assertThat(points.get(0).totalDies()).isEqualTo(468);
    }

    @Test
    void yieldTrendReturnsEmptyListWhenNoData() {
        when(repo.dailyDieCounts(null, DateRange.UNBOUNDED)).thenReturn(List.of());
        assertThat(service.yieldTrend(null, DateRange.UNBOUNDED)).isEmpty();
    }

    @Test
    void unknownLotIsNotFound() {
        when(repo.lotExists(999L)).thenReturn(false);

        assertThatThrownBy(() -> service.yieldTrend(999L, DateRange.UNBOUNDED))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("code", "LOT_NOT_FOUND");
        verify(repo, never()).dailyDieCounts(any(), any());
    }

    @Test
    void paretoSortsDescendingAndCumulativeEndsAtExactly100() {
        when(repo.lotExists(5L)).thenReturn(true);
        // Deliberately unsorted, with a tie (3 vs 2 both = 3) to check the binCode tie-break.
        when(repo.failureBinCounts(5L, DateRange.UNBOUNDED)).thenReturn(List.of(
                new BinCount(3, "SHORT", 3),
                new BinCount(7, "EDGE_DEFECT", 74),
                new BinCount(2, "OPEN", 3)));

        BinParetoResponse res = service.binPareto(5L, DateRange.UNBOUNDED);

        assertThat(res.totalFailures()).isEqualTo(80);
        assertThat(res.items()).extracting(i -> i.binCode()).containsExactly(7, 2, 3);
        assertThat(res.items().get(0).percent()).isEqualByComparingTo("92.50");
        assertThat(res.items().get(1).cumulativePercent()).isEqualByComparingTo("96.25");
        assertThat(res.items().get(2).cumulativePercent()).isEqualByComparingTo("100.00");
    }

    @Test
    void paretoWithNoFailuresIsEmptyNotError() {
        when(repo.failureBinCounts(null, DateRange.UNBOUNDED)).thenReturn(List.of());

        BinParetoResponse res = service.binPareto(null, DateRange.UNBOUNDED);

        assertThat(res.totalFailures()).isZero();
        assertThat(res.items()).isEmpty();
    }

    @Test
    void waferMapComputesWaferYield() {
        when(repo.findWafer(13L)).thenReturn(Optional.of(new WaferHeader(13, 5, "LOT-2611-05", 1, 14, 14)));
        when(repo.findDies(13L)).thenReturn(List.of(
                new Die(0, 0, 1, "PASS", true),
                new Die(1, 0, 1, "PASS", true),
                new Die(2, 0, 1, "PASS", true),
                new Die(3, 0, 7, "EDGE_DEFECT", false)));

        WaferMapResponse res = service.waferMap(13L);

        assertThat(res.totalDies()).isEqualTo(4);
        assertThat(res.passedDies()).isEqualTo(3);
        assertThat(res.yield()).isEqualByComparingTo("75.00");
        assertThat(res.dies()).hasSize(4);
    }

    @Test
    void unknownWaferIsNotFound() {
        when(repo.findWafer(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.waferMap(999L))
                .isInstanceOf(ApiException.class)
                .hasFieldOrPropertyWithValue("code", "WAFER_NOT_FOUND");
    }
}
