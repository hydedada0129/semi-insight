package com.semiinsight.imports;

/** Life cycle of an import job (stored in import_jobs.status). */
public enum ImportStatus {
    /** Created; the upload request is still being processed. */
    PROCESSING,
    /** Every row was accepted and written. */
    COMPLETED,
    /** Some rows were rejected; the rest were written. */
    COMPLETED_WITH_REJECTIONS,
    /** Nothing was written; error_code / error_message say why. */
    FAILED
}
