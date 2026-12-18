package com.semiinsight.imports;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Body of POST /api/imports and GET /api/imports/{id}. Job fields come from PostgreSQL;
 * rejectionSummary, rejections and events come from MongoDB.
 */
public record ImportJobView(long id, String fileName, ImportStatus status, Long lotId, String lotCode,
                            int totalRows, int acceptedRows, int rejectedRows,
                            String errorCode, String errorMessage, Instant createdAt, Instant finishedAt,
                            List<ReasonCount> rejectionSummary, List<RejectionView> rejections,
                            List<EventView> events) {

    public record ReasonCount(String reason, long count) {
    }

    public record RejectionView(int rowNumber, String reason, String message, Map<String, Object> raw) {
    }

    public record EventView(String stage, String message, Instant at) {
    }
}
