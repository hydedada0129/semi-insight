package com.semiinsight.dashboard;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.stereotype.Service;

import com.semiinsight.common.error.ApiException;
import com.semiinsight.dashboard.DashboardDtos.BinParetoItem;
import com.semiinsight.dashboard.DashboardDtos.BinParetoResponse;
import com.semiinsight.dashboard.DashboardDtos.Die;
import com.semiinsight.dashboard.DashboardDtos.WaferMapResponse;
import com.semiinsight.dashboard.DashboardDtos.YieldPoint;
import com.semiinsight.dashboard.DashboardRows.BinCount;
import com.semiinsight.dashboard.DashboardRows.WaferHeader;

/**
 * Dashboard business logic. This is the ONLY place where yield and Pareto
 * percentages are computed; repository and controller never derive them.
 */
@Service
public class DashboardService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final Comparator<BinCount> PARETO_ORDER =
            Comparator.comparingLong(BinCount::count).reversed().thenComparingInt(BinCount::binCode);

    private final DashboardRepository repository;

    public DashboardService(DashboardRepository repository) {
        this.repository = repository;
    }

    public List<YieldPoint> yieldTrend(Long lotId, DateRange range) {
        requireLotIfGiven(lotId);
        return repository.dailyDieCounts(lotId, range).stream()
                .map(d -> new YieldPoint(d.date(), yieldPercent(d.passedDies(), d.totalDies()),
                        d.totalDies(), d.passedDies()))
                .toList();
    }

    public BinParetoResponse binPareto(Long lotId, DateRange range) {
        requireLotIfGiven(lotId);
        List<BinCount> ranked = repository.failureBinCounts(lotId, range).stream()
                .sorted(PARETO_ORDER)
                .toList();
        long totalFailures = ranked.stream().mapToLong(BinCount::count).sum();

        List<BinParetoItem> items = new ArrayList<>(ranked.size());
        long running = 0;
        for (BinCount bin : ranked) {
            running += bin.count();
            // Cumulative share uses the running raw count, so the last item is exactly 100.00.
            items.add(new BinParetoItem(bin.binCode(), bin.binName(), bin.count(),
                    percent(bin.count(), totalFailures), percent(running, totalFailures)));
        }
        return new BinParetoResponse(lotId, totalFailures, items);
    }

    public WaferMapResponse waferMap(long waferId) {
        WaferHeader w = repository.findWafer(waferId).orElseThrow(() -> ApiException.waferNotFound(waferId));
        List<Die> dies = repository.findDies(waferId);
        long passed = dies.stream().filter(Die::passed).count();
        return new WaferMapResponse(w.waferId(), w.lotId(), w.lotCode(), w.waferNo(), w.gridX(), w.gridY(),
                dies.size(), passed, yieldPercent(passed, dies.size()), dies);
    }

    /** Yield (%) = passed dies / total dies x 100. Single definition used by every endpoint. */
    static BigDecimal yieldPercent(long passedDies, long totalDies) {
        return percent(passedDies, totalDies);
    }

    /** part / whole x 100, HALF_UP to 2 decimals; 0.00 when whole is 0. */
    static BigDecimal percent(long part, long whole) {
        if (whole == 0) {
            return BigDecimal.ZERO.setScale(2);
        }
        return BigDecimal.valueOf(part).multiply(HUNDRED)
                .divide(BigDecimal.valueOf(whole), 2, RoundingMode.HALF_UP);
    }

    private void requireLotIfGiven(Long lotId) {
        if (lotId != null && !repository.lotExists(lotId)) {
            throw ApiException.lotNotFound(lotId);
        }
    }
}
