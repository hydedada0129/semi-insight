package com.semiinsight.imports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionOperations;

import com.semiinsight.imports.DataServiceClient.DataServiceException;
import com.semiinsight.imports.DataServiceClient.StructuralCsvException;
import com.semiinsight.imports.ImportAuditStore.AuditWriteException;
import com.semiinsight.imports.ImportDataRepository.Product;

/** Orchestration and failure handling, with every dependency mocked. */
class ImportServiceTest {

    private static final long JOB = 42L;
    private static final byte[] CSV = "lot_code,...\n".getBytes(StandardCharsets.UTF_8);
    private static final Instant T0 = Instant.parse("2026-11-18T08:00:00Z");

    private ImportJobRepository jobs;
    private ImportDataRepository data;
    private ImportAuditStore audit;
    private DataServiceClient dataService;
    private ImportService service;

    @BeforeEach
    void setUp() {
        jobs = mock(ImportJobRepository.class);
        data = mock(ImportDataRepository.class);
        audit = mock(ImportAuditStore.class);
        dataService = mock(DataServiceClient.class);
        service = new ImportService(jobs, data, audit, dataService, TransactionOperations.withoutTransaction());

        when(jobs.createProcessing(anyString())).thenReturn(JOB);
        when(jobs.findById(JOB)).thenReturn(Optional.of(new ImportJobRepository.JobRow(JOB, "a.csv",
                ImportStatus.PROCESSING, null, null, 0, 0, 0, null, null, T0, null)));
        when(data.productCatalog()).thenReturn(Map.of("P1", new Product(1, "P1", 14, 14)));
        when(data.insertLot(anyString(), anyLong(), anyLong(), any())).thenReturn(9L);
        when(data.insertWafers(anyLong(), any())).thenReturn(Map.of(1, 100L, 2, 101L));
    }

    private static EtlResult etl(int acceptedRows, int rejectedRows) {
        List<EtlResult.Row> accepted = java.util.stream.IntStream.range(0, acceptedRows)
                .mapToObj(i -> new EtlResult.Row(1 + i % 2, i, 7, 1, "PASS", true, T0.plusSeconds(i)))
                .toList();
        List<EtlResult.Rejection> rejected = java.util.stream.IntStream.range(0, rejectedRows)
                .mapToObj(i -> new EtlResult.Rejection(100 + i, "MISSING_BIN", "m", Map.of("bin_code", "")))
                .toList();
        return new EtlResult("LOT-X", "P1", acceptedRows + rejectedRows, acceptedRows, rejectedRows,
                accepted, rejected, Map.of());
    }

    @Test
    void cleanFileIsCompletedAndWrittenInOrder() {
        when(dataService.clean(any(), any(), any())).thenReturn(etl(4, 0));

        service.importCsv("a.csv", CSV);

        verify(data).insertLot("LOT-X", 1L, JOB, T0);
        verify(data).insertTestResults(any(), any());
        verify(jobs).markFinished(JOB, ImportStatus.COMPLETED, "LOT-X", 4, 4, 0);
        verify(audit).saveRawLog(JOB, "LOT-X", "a.csv", "lot_code,...\n");
    }

    @Test
    void rowRejectionsGiveCompletedWithRejectionsAndAreStored() {
        EtlResult result = etl(4, 2);
        when(dataService.clean(any(), any(), any())).thenReturn(result);

        service.importCsv("a.csv", CSV);

        verify(jobs).markFinished(JOB, ImportStatus.COMPLETED_WITH_REJECTIONS, "LOT-X", 6, 4, 2);
        verify(audit).saveRejections(JOB, "LOT-X", result.rejected());
    }

    @Test
    void structuralErrorFailsTheJobWith400AndWritesNothing() {
        when(dataService.clean(any(), any(), any()))
                .thenThrow(new StructuralCsvException("MISSING_COLUMNS", "missing required columns: bin_code"));

        assertThatThrownBy(() -> service.importCsv("a.csv", CSV))
                .isInstanceOfSatisfying(ImportFailedException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.code()).isEqualTo("MISSING_COLUMNS");
                });
        verify(jobs).markFailed(JOB, null, 0, 0, "MISSING_COLUMNS", "missing required columns: bin_code");
        verify(data, never()).insertLot(anyString(), anyLong(), anyLong(), any());
    }

    @Test
    void unreachableDataServiceFailsTheJobWith502() {
        when(dataService.clean(any(), any(), any()))
                .thenThrow(new DataServiceException("DATA_SERVICE_UNAVAILABLE", "down", null));

        assertThatThrownBy(() -> service.importCsv("a.csv", CSV))
                .isInstanceOfSatisfying(ImportFailedException.class,
                        e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_GATEWAY));
        verify(jobs).markFailed(eq(JOB), isNull(), anyInt(), anyInt(), eq("DATA_SERVICE_UNAVAILABLE"), any());
    }

    @Test
    void existingLotIs409AndNoDieIsWritten() {
        when(dataService.clean(any(), any(), any())).thenReturn(etl(4, 1));
        when(data.lotCodeExists("LOT-X")).thenReturn(true);

        assertThatThrownBy(() -> service.importCsv("a.csv", CSV))
                .isInstanceOfSatisfying(ImportFailedException.class,
                        e -> assertThat(e.code()).isEqualTo("LOT_ALREADY_EXISTS"));
        verify(jobs).markFailed(eq(JOB), eq("LOT-X"), eq(5), eq(1), eq("LOT_ALREADY_EXISTS"), any());
        verify(audit).saveRejections(eq(JOB), eq("LOT-X"), any());   // rejected_rows=1 must be backed by MongoDB
        verify(data, never()).insertTestResults(any(), any());
    }

    @Test
    void concurrentDuplicateCaughtByUniqueConstraintIsAlso409() {
        when(dataService.clean(any(), any(), any())).thenReturn(etl(4, 0));
        when(data.insertLot(anyString(), anyLong(), anyLong(), any())).thenThrow(new DuplicateKeyException("dup"));

        assertThatThrownBy(() -> service.importCsv("a.csv", CSV))
                .isInstanceOfSatisfying(ImportFailedException.class,
                        e -> assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void everyRowRejectedIsNoValidRows() {
        when(dataService.clean(any(), any(), any())).thenReturn(etl(0, 3));

        assertThatThrownBy(() -> service.importCsv("a.csv", CSV))
                .isInstanceOfSatisfying(ImportFailedException.class,
                        e -> assertThat(e.code()).isEqualTo("NO_VALID_ROWS"));
        verify(jobs).markFailed(eq(JOB), eq("LOT-X"), eq(3), eq(3), eq("NO_VALID_ROWS"), any());
    }

    @Test
    void databaseFailureDuringTheTransactionFailsTheJob() {
        when(dataService.clean(any(), any(), any())).thenReturn(etl(4, 0));
        doThrow(new DataIntegrityViolationException("check violated")).when(data).insertTestResults(any(), any());

        assertThatThrownBy(() -> service.importCsv("a.csv", CSV))
                .isInstanceOfSatisfying(ImportFailedException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                    assertThat(e.code()).isEqualTo("DB_WRITE_FAILED");
                });
        verify(jobs, never()).markFinished(anyLong(), any(), any(), anyInt(), anyInt(), anyInt());
        verify(jobs).markFailed(eq(JOB), eq("LOT-X"), anyInt(), anyInt(), eq("DB_WRITE_FAILED"), any());
    }

    @Test
    void mongoFailureBeforeTheTransactionFailsTheJobAndSkipsPostgres() {
        when(dataService.clean(any(), any(), any())).thenReturn(etl(4, 1));
        doThrow(new AuditWriteException("rejected rows", new RuntimeException("mongo down")))
                .when(audit).saveRejections(anyLong(), any(), any());

        assertThatThrownBy(() -> service.importCsv("a.csv", CSV))
                .isInstanceOfSatisfying(ImportFailedException.class,
                        e -> assertThat(e.code()).isEqualTo("AUDIT_WRITE_FAILED"));
        verify(data, never()).insertLot(anyString(), anyLong(), anyLong(), any());
    }

    @Test
    void nonUtf8FileIsRejectedAsInvalidCsv() {
        byte[] latin1 = "lot_code\nLOT-\u00e9".getBytes(StandardCharsets.ISO_8859_1);

        assertThatThrownBy(() -> service.importCsv("a.csv", latin1))
                .isInstanceOfSatisfying(ImportFailedException.class,
                        e -> assertThat(e.code()).isEqualTo("INVALID_CSV"));
        verify(dataService, never()).clean(any(), any(), any());
    }
}
