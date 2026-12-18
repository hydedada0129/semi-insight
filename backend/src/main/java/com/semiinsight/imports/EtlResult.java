package com.semiinsight.imports;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Response of the data-service {@code POST /etl/clean} (see docs/api-contract.md). */
public record EtlResult(String lotCode, String productCode, int totalRows, int acceptedCount, int rejectedCount,
                        List<Row> accepted, List<Rejection> rejected, Map<String, Integer> rejectedSummary) {

    /** One cleaned die result, ready to insert. */
    public record Row(int waferNo, int dieX, int dieY, int binCode, String binName, boolean passed,
                      Instant testedAt) {
    }

    /** One rejected CSV row: line number, reason code, readable message and the original cells. */
    public record Rejection(int rowNumber, String reason, String message, Map<String, String> raw) {
    }
}
