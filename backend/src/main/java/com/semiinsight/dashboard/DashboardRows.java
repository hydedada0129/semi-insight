package com.semiinsight.dashboard;

import java.time.LocalDate;

/** Raw rows returned by DashboardRepository: counts only, no derived percentages. */
public final class DashboardRows {

    private DashboardRows() {
    }

    /** Die counts for one UTC test date. */
    public record DailyDieCount(LocalDate date, long totalDies, long passedDies) {
    }

    /** Number of failing dies in one bin. */
    public record BinCount(int binCode, String binName, long count) {
    }

    /** Wafer identity plus the product's die grid size. */
    public record WaferHeader(long waferId, long lotId, String lotCode, int waferNo, int gridX, int gridY) {
    }
}
