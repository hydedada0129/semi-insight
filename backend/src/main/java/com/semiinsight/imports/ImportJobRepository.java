package com.semiinsight.imports;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** PostgreSQL access to import_jobs: the persisted state of every upload. */
@Repository
public class ImportJobRepository {

    /** One import_jobs row, plus the id of the lot it created (if any). */
    public record JobRow(long id, String fileName, ImportStatus status, Long lotId, String lotCode,
                         int totalRows, int acceptedRows, int rejectedRows,
                         String errorCode, String errorMessage, Instant createdAt, Instant finishedAt) {
    }

    private final JdbcClient jdbc;

    public ImportJobRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Creates the job in its own (auto-committed) statement so it survives any later failure. */
    public long createProcessing(String fileName) {
        return jdbc.sql("""
                INSERT INTO import_jobs (file_name, status) VALUES (:fileName, 'PROCESSING')
                RETURNING id
                """)
                .param("fileName", fileName)
                .query(Long.class)
                .single();
    }

    /** Final status of a successful import. Called inside the same transaction as the data inserts. */
    public void markFinished(long id, ImportStatus status, String lotCode, int total, int accepted, int rejected) {
        jdbc.sql("""
                UPDATE import_jobs
                SET status = :status, lot_code = :lotCode, total_rows = :total, accepted_rows = :accepted,
                    rejected_rows = :rejected, error_code = NULL, error_message = NULL, finished_at = now()
                WHERE id = :id
                """)
                .param("status", status.name())
                .param("lotCode", lotCode)
                .param("total", total)
                .param("accepted", accepted)
                .param("rejected", rejected)
                .param("id", id)
                .update();
    }

    /** FAILED means no die was written, so accepted_rows is always 0. */
    public void markFailed(long id, String lotCode, int total, int rejected, String errorCode, String errorMessage) {
        jdbc.sql("""
                UPDATE import_jobs
                SET status = 'FAILED', lot_code = :lotCode, total_rows = :total, accepted_rows = 0,
                    rejected_rows = :rejected, error_code = :errorCode, error_message = :errorMessage,
                    finished_at = now()
                WHERE id = :id
                """)
                .param("lotCode", lotCode)
                .param("total", total)
                .param("rejected", rejected)
                .param("errorCode", errorCode)
                .param("errorMessage", errorMessage)
                .param("id", id)
                .update();
    }

    public Optional<JobRow> findById(long id) {
        return jdbc.sql("""
                SELECT j.id, j.file_name, j.status, l.id AS lot_id, j.lot_code, j.total_rows, j.accepted_rows,
                       j.rejected_rows, j.error_code, j.error_message, j.created_at, j.finished_at
                FROM import_jobs j
                LEFT JOIN lots l ON l.import_job_id = j.id
                WHERE j.id = :id
                """)
                .param("id", id)
                .query(ImportJobRepository::mapRow)
                .optional();
    }

    private static JobRow mapRow(ResultSet rs, int i) throws SQLException {
        long lotId = rs.getLong("lot_id");
        return new JobRow(rs.getLong("id"), rs.getString("file_name"), ImportStatus.valueOf(rs.getString("status")),
                rs.wasNull() ? null : lotId, rs.getString("lot_code"), rs.getInt("total_rows"),
                rs.getInt("accepted_rows"), rs.getInt("rejected_rows"), rs.getString("error_code"),
                rs.getString("error_message"), toInstant(rs.getTimestamp("created_at")),
                toInstant(rs.getTimestamp("finished_at")));
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
