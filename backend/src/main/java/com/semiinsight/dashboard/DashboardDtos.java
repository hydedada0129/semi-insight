package com.semiinsight.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Response bodies of the dashboard API (shapes defined in docs/api-contract.md). */
public final class DashboardDtos {

    private DashboardDtos() {
    }

    public record YieldPoint(LocalDate date, BigDecimal yield, long totalDies, long passedDies) {
    }

    public record BinParetoItem(int binCode, String binName, long count,
                                BigDecimal percent, BigDecimal cumulativePercent) {
    }

    public record BinParetoResponse(Long lotId, long totalFailures, List<BinParetoItem> items) {
    }

    public record Die(int x, int y, int binCode, String binName, boolean passed) {
    }

    public record WaferMapResponse(long waferId, long lotId, String lotCode, int waferNo, int gridX, int gridY,
                                   long totalDies, long passedDies, BigDecimal yield, List<Die> dies) {
    }
}
