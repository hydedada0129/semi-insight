package com.semiinsight.imports;

import org.springframework.http.HttpStatus;

import com.semiinsight.common.error.ApiException;

/** An import that ended as FAILED. Carries the job so the error response still shows id and status. */
public class ImportFailedException extends ApiException {

    private final transient ImportJobView job;

    public ImportFailedException(HttpStatus status, String code, String message, ImportJobView job) {
        super(status, code, message);
        this.job = job;
    }

    public ImportJobView job() {
        return job;
    }
}
