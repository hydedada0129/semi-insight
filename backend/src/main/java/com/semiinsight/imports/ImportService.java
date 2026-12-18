package com.semiinsight.imports;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;

import com.semiinsight.common.error.ApiException;
import com.semiinsight.imports.DataServiceClient.DataServiceException;
import com.semiinsight.imports.DataServiceClient.ProductGrid;
import com.semiinsight.imports.DataServiceClient.StructuralCsvException;
import com.semiinsight.imports.ImportAuditStore.AuditWriteException;
import com.semiinsight.imports.ImportDataRepository.Product;

/**
 * Orchestrates one CSV import (synchronously, inside the upload request):
 *
 * <ol>
 *   <li>create the import_jobs row as PROCESSING (committed on its own, so it survives failures)</li>
 *   <li>send the CSV to the Python data-service for cleaning (Python never writes a database)</li>
 *   <li>store the raw CSV and rejected rows in MongoDB</li>
 *   <li>refuse a lot code that already exists (409)</li>
 *   <li>ONE PostgreSQL transaction: lot, wafers, test_results and the job's final status</li>
 * </ol>
 *
 * Every failure path marks the job FAILED and throws {@link ImportFailedException}; nothing is
 * ever reported as successful unless step 5 committed.
 */
@Service
public class ImportService {

    static final int MAX_REJECTIONS_SHOWN = 100;
    private static final Logger log = LoggerFactory.getLogger(ImportService.class);

    private final ImportJobRepository jobs;
    private final ImportDataRepository data;
    private final ImportAuditStore audit;
    private final DataServiceClient dataService;
    private final TransactionOperations tx;

    public ImportService(ImportJobRepository jobs, ImportDataRepository data, ImportAuditStore audit,
                         DataServiceClient dataService, TransactionOperations tx) {
        this.jobs = jobs;
        this.data = data;
        this.audit = audit;
        this.dataService = dataService;
        this.tx = tx;
    }

    public ImportJobView importCsv(String fileName, byte[] content) {
        long jobId = jobs.createProcessing(fileName);
        try {
            return process(jobId, fileName, content);
        } catch (ImportFailedException e) {
            throw e;
        } catch (AuditWriteException e) {
            log.error("Import job {}: MongoDB write failed", jobId, e);
            throw fail(jobId, null, 0, 0, HttpStatus.INTERNAL_SERVER_ERROR, "AUDIT_WRITE_FAILED", e.getMessage());
        } catch (RuntimeException e) {
            log.error("Import job {}: unexpected failure", jobId, e);
            throw fail(jobId, null, 0, 0, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                    "Unexpected error while importing");
        }
    }

    private ImportJobView process(long jobId, String fileName, byte[] content) {
        audit.recordEvent(jobId, null, "RECEIVED", "Upload received: " + fileName + " (" + content.length + " bytes)");

        String csv = decodeUtf8(content);
        if (csv == null) {
            audit.saveRawLog(jobId, null, fileName, new String(content, StandardCharsets.UTF_8));
            throw fail(jobId, null, 0, 0, HttpStatus.BAD_REQUEST, "INVALID_CSV", "The file is not valid UTF-8 text");
        }

        Map<String, Product> products = data.productCatalog();
        EtlResult etl;
        try {
            etl = dataService.clean(fileName, csv, products.values().stream().collect(
                    Collectors.toMap(Product::code, p -> new ProductGrid(p.gridX(), p.gridY()))));
        } catch (StructuralCsvException e) {
            audit.saveRawLog(jobId, null, fileName, csv);
            throw fail(jobId, null, 0, 0, HttpStatus.BAD_REQUEST, e.code(), e.getMessage());
        } catch (DataServiceException e) {
            audit.saveRawLog(jobId, null, fileName, csv);
            throw fail(jobId, null, 0, 0, HttpStatus.BAD_GATEWAY, e.code(), e.getMessage());
        }

        String lotCode = etl.lotCode();
        int total = etl.totalRows();
        int accepted = etl.accepted().size();
        int rejected = etl.rejected().size();
        audit.saveRawLog(jobId, lotCode, fileName, csv);
        audit.recordEvent(jobId, lotCode, "ETL_COMPLETED",
                "Cleaned " + total + " rows: " + accepted + " accepted, " + rejected + " rejected");

        // Saved before any outcome is decided, so the job's rejected_rows always matches what MongoDB holds.
        audit.saveRejections(jobId, lotCode, etl.rejected());

        // Duplicate protection (friendly check); the UNIQUE constraint on lots.lot_code is the real guard.
        if (data.lotCodeExists(lotCode)) {
            throw fail(jobId, lotCode, total, rejected, HttpStatus.CONFLICT, "LOT_ALREADY_EXISTS",
                    "Lot " + lotCode + " has already been imported; no rows were written");
        }
        if (accepted == 0) {
            throw fail(jobId, lotCode, total, rejected, HttpStatus.BAD_REQUEST, "NO_VALID_ROWS",
                    "All " + total + " rows were rejected; nothing to import");
        }

        Product product = products.get(etl.productCode());
        if (product == null) {   // the data-service only accepts known products; guard anyway
            throw fail(jobId, lotCode, total, rejected, HttpStatus.BAD_REQUEST, "UNKNOWN_PRODUCT",
                    "Unknown product " + etl.productCode());
        }
        ImportStatus status = rejected == 0 ? ImportStatus.COMPLETED : ImportStatus.COMPLETED_WITH_REJECTIONS;
        long lotId;
        try {
            lotId = tx.execute(txStatus -> writeLot(jobId, etl, product, status));
        } catch (DuplicateKeyException e) {
            throw fail(jobId, lotCode, total, rejected, HttpStatus.CONFLICT, "LOT_ALREADY_EXISTS",
                    "Lot " + lotCode + " was imported by another request; no rows were written");
        } catch (DataAccessException e) {
            log.error("Import job {}: PostgreSQL write failed, transaction rolled back", jobId, e);
            throw fail(jobId, lotCode, total, rejected, HttpStatus.INTERNAL_SERVER_ERROR, "DB_WRITE_FAILED",
                    "Writing to PostgreSQL failed; the transaction was rolled back and no rows were written");
        }

        audit.recordEventQuietly(jobId, lotCode, "IMPORT_COMPLETED",
                status + ": lot " + lotCode + " (id " + lotId + "), " + accepted + " dies written");
        return view(jobId);
    }

    /** Runs inside one transaction: lot -> wafers -> test_results -> job status. All or nothing. */
    private long writeLot(long jobId, EtlResult etl, Product product, ImportStatus status) {
        List<EtlResult.Row> rows = etl.accepted();
        Map<Integer, Instant> waferTestedAt = new TreeMap<>();
        for (EtlResult.Row r : rows) {
            waferTestedAt.merge(r.waferNo(), r.testedAt(), (a, b) -> a.isBefore(b) ? a : b);
        }
        Instant lotTestedAt = rows.stream().map(EtlResult.Row::testedAt).min(Comparator.naturalOrder()).orElseThrow();

        long lotId = data.insertLot(etl.lotCode(), product.id(), jobId, lotTestedAt);
        Map<Integer, Long> waferIds = data.insertWafers(lotId, waferTestedAt);
        data.insertTestResults(waferIds, rows);
        jobs.markFinished(jobId, status, etl.lotCode(), etl.totalRows(), rows.size(), etl.rejected().size());
        return lotId;
    }

    public ImportJobView getJob(long id) {
        if (jobs.findById(id).isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "IMPORT_JOB_NOT_FOUND", "Import job " + id + " not found");
        }
        return view(id);
    }

    // ------------------------------------------------------------------ helpers

    /** Marks the job FAILED (best effort if PostgreSQL itself is down) and builds the error to throw. */
    private ImportFailedException fail(long jobId, String lotCode, int total, int rejected,
                                       HttpStatus status, String code, String message) {
        try {
            jobs.markFailed(jobId, lotCode, total, rejected, code, message);
        } catch (RuntimeException e) {
            log.error("Import job {}: could not mark FAILED ({}); it stays PROCESSING", jobId, code, e);
        }
        audit.recordEventQuietly(jobId, lotCode, "IMPORT_FAILED", code + ": " + message);
        return new ImportFailedException(status, code, message, viewQuietly(jobId));
    }

    private ImportJobView view(long id) {
        ImportJobRepository.JobRow j = jobs.findById(id).orElseThrow();
        List<ImportJobView.ReasonCount> summary = List.of();
        List<ImportJobView.RejectionView> rejections = List.of();
        List<ImportJobView.EventView> events = List.of();
        try {
            summary = audit.rejectionSummary(id);
            rejections = audit.rejections(id, MAX_REJECTIONS_SHOWN);
            events = audit.events(id);
        } catch (RuntimeException e) {
            log.warn("Import job {}: could not read audit data from MongoDB", id, e);
        }
        return new ImportJobView(j.id(), j.fileName(), j.status(), j.lotId(), j.lotCode(), j.totalRows(),
                j.acceptedRows(), j.rejectedRows(), j.errorCode(), j.errorMessage(), j.createdAt(), j.finishedAt(),
                summary, rejections, events);
    }

    private ImportJobView viewQuietly(long id) {
        try {
            return view(id);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String decodeUtf8(byte[] content) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(content))
                    .toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }
}
