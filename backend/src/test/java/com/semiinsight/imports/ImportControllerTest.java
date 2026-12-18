package com.semiinsight.imports;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.semiinsight.common.error.ApiException;

/** Upload checks done before any job exists, and the HTTP mapping of import outcomes. */
@WebMvcTest(ImportController.class)
class ImportControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ImportService service;

    private static ImportJobView job(long id, ImportStatus status, String errorCode) {
        return new ImportJobView(id, "a.csv", status, status == ImportStatus.FAILED ? null : 9L, "LOT-X",
                10, status == ImportStatus.FAILED ? 0 : 9, 1, errorCode, null, Instant.now(), Instant.now(),
                List.of(new ImportJobView.ReasonCount("DUPLICATE_DIE", 1)), List.of(), List.of());
    }

    private static MockMultipartFile csv(String name, String content) {
        return new MockMultipartFile("file", name, "text/csv", content.getBytes());
    }

    @Test
    void successfulImportIs201WithLocationAndCounts() throws Exception {
        when(service.importCsv(eq("a.csv"), any())).thenReturn(job(10, ImportStatus.COMPLETED_WITH_REJECTIONS, null));

        mvc.perform(multipart("/api/imports").file(csv("a.csv", "x")))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/imports/10"))
                .andExpect(jsonPath("$.status").value("COMPLETED_WITH_REJECTIONS"))
                .andExpect(jsonPath("$.acceptedRows").value(9))
                .andExpect(jsonPath("$.rejectedRows").value(1))
                .andExpect(jsonPath("$.rejectionSummary[0].reason").value("DUPLICATE_DIE"));
    }

    @Test
    void missingFileIs400AndCreatesNoJob() throws Exception {
        mvc.perform(multipart("/api/imports"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("MISSING_FILE"));
        verifyNoInteractions(service);
    }

    @Test
    void nonCsvIs400AndCreatesNoJob() throws Exception {
        mvc.perform(multipart("/api/imports").file(csv("notes.txt", "x")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_FILE_TYPE"));
        verifyNoInteractions(service);
    }

    @Test
    void emptyFileIs400AndCreatesNoJob() throws Exception {
        mvc.perform(multipart("/api/imports").file(csv("a.csv", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("EMPTY_FILE"));
        verifyNoInteractions(service);
    }

    @Test
    void failedImportKeepsItsStatusAndCarriesTheJob() throws Exception {
        when(service.importCsv(any(), any())).thenThrow(new ImportFailedException(HttpStatus.CONFLICT,
                "LOT_ALREADY_EXISTS", "Lot LOT-X has already been imported", job(11, ImportStatus.FAILED,
                        "LOT_ALREADY_EXISTS")));

        mvc.perform(multipart("/api/imports").file(csv("a.csv", "x")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("LOT_ALREADY_EXISTS"))
                .andExpect(jsonPath("$.importJob.id").value(11))
                .andExpect(jsonPath("$.importJob.status").value("FAILED"));
    }

    @Test
    void unknownJobIs404() throws Exception {
        when(service.getJob(999)).thenThrow(
                new ApiException(HttpStatus.NOT_FOUND, "IMPORT_JOB_NOT_FOUND", "Import job 999 not found"));

        mvc.perform(get("/api/imports/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("IMPORT_JOB_NOT_FOUND"))
                .andExpect(jsonPath("$.importJob").doesNotExist());
    }
}
