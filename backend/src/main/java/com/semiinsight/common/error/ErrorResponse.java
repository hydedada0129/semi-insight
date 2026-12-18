package com.semiinsight.common.error;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The single error body shape used by every endpoint (see docs/api-contract.md).
 * {@code importJob} is only present on import failures, so the caller still gets the job id and status.
 */
public record ErrorResponse(int status, String error, String message, String path,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Object importJob) {

    public ErrorResponse(int status, String error, String message, String path) {
        this(status, error, message, path, null);
    }
}
