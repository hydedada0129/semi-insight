package com.semiinsight.common.error;

/** The single error body shape used by every endpoint (see docs/api-contract.md). */
public record ErrorResponse(int status, String error, String message, String path) {
}
