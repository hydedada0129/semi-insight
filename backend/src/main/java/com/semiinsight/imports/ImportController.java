package com.semiinsight.imports;

import java.io.IOException;
import java.net.URI;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.semiinsight.common.error.ApiException;

/**
 * The only public entry point for CSV data. Checks the upload itself (present, .csv, size)
 * before any import job exists; content checks happen in the data-service.
 */
@RestController
@RequestMapping("/api/imports")
public class ImportController {

    private final ImportService service;
    private final long maxBytes;

    public ImportController(ImportService service,
                            @Value("${spring.servlet.multipart.max-file-size}") DataSize maxFileSize) {
        this.service = service;
        this.maxBytes = maxFileSize.toBytes();
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportJobView> upload(@RequestParam(value = "file", required = false) MultipartFile file)
            throws IOException {
        if (file == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MISSING_FILE",
                    "A CSV file is required in the multipart field 'file'");
        }
        String fileName = StringUtils.getFilename(StringUtils.cleanPath(
                file.getOriginalFilename() == null ? "" : file.getOriginalFilename()));
        if (fileName == null || !fileName.toLowerCase(Locale.ROOT).endsWith(".csv")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE_TYPE", "Only .csv files can be imported");
        }
        if (file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_FILE", "The file is empty");
        }
        if (file.getSize() > maxBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE",
                    "The file exceeds the " + DataSize.ofBytes(maxBytes).toMegabytes() + " MB limit");
        }

        ImportJobView job = service.importCsv(truncate(fileName, 255), file.getBytes());
        return ResponseEntity.created(URI.create("/api/imports/" + job.id())).body(job);
    }

    @GetMapping("/{id}")
    public ImportJobView get(@PathVariable long id) {
        return service.getJob(id);
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(s.length() - max);
    }
}
