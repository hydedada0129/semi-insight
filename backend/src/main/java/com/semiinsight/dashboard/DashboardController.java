package com.semiinsight.dashboard;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.semiinsight.dashboard.DashboardDtos.BinParetoResponse;
import com.semiinsight.dashboard.DashboardDtos.WaferMapResponse;
import com.semiinsight.dashboard.DashboardDtos.YieldPoint;

/**
 * Receives and validates request parameters, then delegates. No calculations here:
 * type/format errors are handled by GlobalExceptionHandler, and DateRange rejects from &gt; to.
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService service;

    public DashboardController(DashboardService service) {
        this.service = service;
    }

    @GetMapping("/yield-trend")
    public List<YieldPoint> yieldTrend(
            @RequestParam(required = false) Long lotId,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to) {
        return service.yieldTrend(lotId, new DateRange(from, to));
    }

    @GetMapping("/bin-pareto")
    public BinParetoResponse binPareto(
            @RequestParam(required = false) Long lotId,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to) {
        return service.binPareto(lotId, new DateRange(from, to));
    }

    @GetMapping("/wafer-map")
    public WaferMapResponse waferMap(@RequestParam long waferId) {
        return service.waferMap(waferId);
    }
}
