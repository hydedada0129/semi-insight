package com.semiinsight.common.error;

import org.springframework.http.HttpStatus;

/**
 * An expected, client-facing error. Carries the HTTP status and the stable
 * error code from docs/api-contract.md; GlobalExceptionHandler turns it into JSON.
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }

    public static ApiException invalidDateRange(Object from, Object to) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_DATE_RANGE",
                "from (" + from + ") must not be after to (" + to + ")");
    }

    public static ApiException lotNotFound(long lotId) {
        return new ApiException(HttpStatus.NOT_FOUND, "LOT_NOT_FOUND", "Lot " + lotId + " not found");
    }

    public static ApiException waferNotFound(long waferId) {
        return new ApiException(HttpStatus.NOT_FOUND, "WAFER_NOT_FOUND", "Wafer " + waferId + " not found");
    }
}
