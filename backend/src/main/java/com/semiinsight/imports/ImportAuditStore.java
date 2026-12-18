package com.semiinsight.imports;

import static org.springframework.data.mongodb.core.aggregation.Aggregation.group;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.match;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.newAggregation;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.sort;

import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import com.semiinsight.imports.ImportJobView.EventView;
import com.semiinsight.imports.ImportJobView.ReasonCount;
import com.semiinsight.imports.ImportJobView.RejectionView;

/**
 * MongoDB side of an import: the original CSV (raw_logs), stage events (import_events) and
 * rejected rows with their raw content (import_rejections). Every document carries importJobId
 * and lotCode (null when the file was rejected before a lot could be identified).
 */
@Component
public class ImportAuditStore {

    static final String RAW_LOGS = "raw_logs";
    static final String EVENTS = "import_events";
    static final String REJECTIONS = "import_rejections";

    private static final Logger log = LoggerFactory.getLogger(ImportAuditStore.class);

    /** A required audit write failed; the import must not be reported as successful. */
    public static class AuditWriteException extends RuntimeException {
        AuditWriteException(String what, Throwable cause) {
            super("Could not write " + what + " to MongoDB", cause);
        }
    }

    private final MongoTemplate mongo;

    public ImportAuditStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    // ------------------------------------------------------------------ writes

    public void recordEvent(long jobId, String lotCode, String stage, String message) {
        insert(EVENTS, new Document("importJobId", jobId).append("lotCode", lotCode).append("stage", stage)
                .append("message", message).append("at", new Date()), "import event " + stage);
    }

    /** For events after the outcome is already decided (PostgreSQL holds the authoritative status). */
    public void recordEventQuietly(long jobId, String lotCode, String stage, String message) {
        try {
            recordEvent(jobId, lotCode, stage, message);
        } catch (RuntimeException e) {
            log.warn("Import job {}: could not record {} event", jobId, stage, e);
        }
    }

    public void saveRawLog(long jobId, String lotCode, String fileName, String csvText) {
        List<String> lines = csvText.lines().toList();
        insert(RAW_LOGS, new Document("importJobId", jobId).append("lotCode", lotCode)
                .append("source", "CSV_UPLOAD").append("format", "CSV").append("fileName", fileName)
                .append("receivedAt", new Date()).append("lineCount", lines.size()).append("lines", lines),
                "raw log");
    }

    public void saveRejections(long jobId, String lotCode, List<EtlResult.Rejection> rejections) {
        if (rejections.isEmpty()) {
            return;
        }
        Date now = new Date();
        List<Document> docs = rejections.stream()
                .map(r -> new Document("importJobId", jobId).append("lotCode", lotCode)
                        .append("rowNumber", r.rowNumber()).append("reason", r.reason())
                        .append("message", r.message()).append("raw", new Document(new LinkedHashMap<String, Object>(r.raw())))
                        .append("recordedAt", now))
                .toList();
        try {
            mongo.getCollection(REJECTIONS).insertMany(docs);
        } catch (RuntimeException e) {
            throw new AuditWriteException("rejected rows", e);
        }
    }

    private void insert(String collection, Document doc, String what) {
        try {
            mongo.getCollection(collection).insertOne(doc);
        } catch (RuntimeException e) {
            throw new AuditWriteException(what, e);
        }
    }

    // ------------------------------------------------------------------ reads

    public List<ReasonCount> rejectionSummary(long jobId) {
        return mongo.aggregate(newAggregation(
                        match(Criteria.where("importJobId").is(jobId)),
                        group("reason").count().as("count"),
                        sort(Sort.by("_id"))), REJECTIONS, Document.class)
                .getMappedResults().stream()
                .map(d -> new ReasonCount(d.getString("_id"), ((Number) d.get("count")).longValue()))
                .toList();
    }

    public List<RejectionView> rejections(long jobId, int limit) {
        Query q = Query.query(Criteria.where("importJobId").is(jobId))
                .with(Sort.by("rowNumber")).limit(limit);
        return mongo.find(q, Document.class, REJECTIONS).stream()
                .map(d -> new RejectionView(((Number) d.get("rowNumber")).intValue(), d.getString("reason"),
                        d.getString("message"), d.get("raw", Document.class)))
                .toList();
    }

    public List<EventView> events(long jobId) {
        Query q = Query.query(Criteria.where("importJobId").is(jobId)).with(Sort.by("at", "_id"));
        return mongo.find(q, Document.class, EVENTS).stream()
                .map(d -> new EventView(d.getString("stage"), d.getString("message"), toInstant(d.getDate("at"))))
                .toList();
    }

    private static Instant toInstant(Date date) {
        return date == null ? null : date.toInstant();
    }
}
