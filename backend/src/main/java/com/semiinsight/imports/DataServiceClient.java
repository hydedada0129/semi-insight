package com.semiinsight.imports;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/** HTTP client for the internal Python data-service ({@code POST /etl/clean}). */
@Component
public class DataServiceClient {

    /** The CSV is structurally unusable (data-service answered 422). Reject the whole file. */
    public static class StructuralCsvException extends RuntimeException {
        private final String code;

        public StructuralCsvException(String code, String message) {
            super(message);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    /** The data-service could not be reached or answered unexpectedly. */
    public static class DataServiceException extends RuntimeException {
        private final String code;

        public DataServiceException(String code, String message, Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    public record ProductGrid(int gridX, int gridY) {
    }

    private record CleanRequest(String fileName, String csv, Map<String, ProductGrid> products) {
    }

    private final RestClient rest;
    private final ObjectMapper json;

    public DataServiceClient(@Value("${semiinsight.data-service-url}") String baseUrl,
                             @Value("${semiinsight.data-service-connect-timeout}") Duration connectTimeout,
                             @Value("${semiinsight.data-service-read-timeout}") Duration readTimeout,
                             ObjectMapper json) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connectTimeout);
        factory.setReadTimeout(readTimeout);
        this.rest = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
        this.json = json;
    }

    public EtlResult clean(String fileName, String csv, Map<String, ProductGrid> products) {
        try {
            EtlResult result = rest.post().uri("/etl/clean")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new CleanRequest(fileName, csv, products))
                    .retrieve()
                    .onStatus(status -> status.value() == 422, (req, res) -> {
                        throw structuralError(res.getBody().readAllBytes());
                    })
                    .onStatus(status -> status.isError(), (req, res) -> {
                        throw new DataServiceException("DATA_SERVICE_ERROR",
                                "data-service answered HTTP " + res.getStatusCode().value(), null);
                    })
                    .body(EtlResult.class);
            if (result == null || result.accepted() == null || result.rejected() == null) {
                throw new DataServiceException("DATA_SERVICE_ERROR", "data-service returned an empty result", null);
            }
            return result;
        } catch (ResourceAccessException e) {
            throw new DataServiceException("DATA_SERVICE_UNAVAILABLE",
                    "data-service is not reachable (" + e.getMostSpecificCause().getMessage() + ")", e);
        } catch (RestClientException e) {
            throw new DataServiceException("DATA_SERVICE_ERROR", "unexpected data-service response", e);
        }
    }

    /** 422 with {error, message} is a structural CSV error; any other 422 (e.g. request validation) is a bug. */
    private RuntimeException structuralError(byte[] body) {
        try {
            JsonNode node = json.readTree(body);
            if (node.hasNonNull("error") && node.hasNonNull("message")) {
                return new StructuralCsvException(node.get("error").asText(), node.get("message").asText());
            }
        } catch (IOException ignored) {
            // fall through
        }
        return new DataServiceException("DATA_SERVICE_ERROR", "data-service rejected the request", null);
    }
}
