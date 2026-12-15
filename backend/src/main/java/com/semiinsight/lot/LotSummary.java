package com.semiinsight.lot;

import java.time.Instant;
import java.util.List;

/** A lot and its wafers, used to populate the dashboard's lot / wafer selectors. */
public record LotSummary(long id, String lotCode, String productCode, Instant testedAt, List<WaferRef> wafers) {

    public record WaferRef(long id, int waferNo) {
    }
}
