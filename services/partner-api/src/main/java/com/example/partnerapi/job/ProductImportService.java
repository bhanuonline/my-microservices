package com.example.partnerapi.job;

import com.example.partnerapi.config.PartnerApiProperties;
import com.example.partnerapi.csv.CsvReader;
import com.example.partnerapi.error.ErrorCode;
import com.example.partnerapi.error.Exceptions.BusinessRuleViolationException;
import com.example.partnerapi.error.Exceptions.FieldRuleViolationException;
import com.example.partnerapi.error.FieldViolation;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Accepts product-import uploads.
 *
 * <p><b>Fail fast, then go async.</b> Everything that can be checked cheaply is checked
 * <i>before</i> the 202: size, declared type, UTF-8, CSV syntax, header, row count. A partner
 * uploading the wrong file learns it immediately (413 / 415 / 422) instead of polling a job
 * that fails a second later. Only row-level work (validation per row, inserts) is deferred.
 *
 * <p>Upload hardening: size is enforced by the container <i>and</i> here; the client's
 * {@code Content-Type} and file name are hints, never trusted (the content must decode as
 * strict UTF-8 and parse as CSV); the file is stored under a server-generated name.
 */
@Service
public class ProductImportService {

    private static final Set<String> CSV_TYPES = Set.of("text/csv", "application/csv", "text/plain",
            "application/vnd.ms-excel");    // what browsers on Windows send for .csv

    private final JobService jobs;
    private final JobFileStore store;
    private final PartnerApiProperties.Imports config;

    /**
     * @param jobs       job submission
     * @param store      upload storage
     * @param properties limits
     */
    public ProductImportService(JobService jobs, JobFileStore store, PartnerApiProperties properties) {
        this.jobs = jobs;
        this.store = store;
        this.config = properties.imports();
    }

    /**
     * Stored parameters.
     *
     * @param dryRun   validate only
     * @param rows     data rows in the file
     * @param filename sanitised original name, for display
     */
    public record Params(boolean dryRun, int rows, String filename) {
    }

    /**
     * @param partnerId owner
     * @param file      uploaded part
     * @param dryRun    validate only
     * @return the queued job
     */
    public Job submit(String partnerId, MultipartFile file, boolean dryRun) {
        if (file.isEmpty()) {
            throw new BusinessRuleViolationException(ErrorCode.INVALID_FILE, "The uploaded file is empty");
        }
        if (file.getSize() > config.maxFileSize().toBytes()) {
            throw new BusinessRuleViolationException(ErrorCode.PAYLOAD_TOO_LARGE,
                    "The file exceeds %d KB".formatted(config.maxFileSize().toKilobytes()));
        }
        checkDeclaredType(file);
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        String text = strictUtf8(bytes);
        List<CsvReader.Row> rows;
        try {
            rows = CsvReader.parse(text);
        } catch (CsvReader.CsvFormatException e) {
            throw new BusinessRuleViolationException(ErrorCode.INVALID_FILE, "The file is not valid CSV: " + e.getMessage());
        }
        if (rows.isEmpty()) {
            throw new BusinessRuleViolationException(ErrorCode.INVALID_FILE, "The file has no header row");
        }
        List<FieldViolation> headerProblems = new ArrayList<>();
        ProductCsv.fromHeader(rows.get(0).cells(), headerProblems);
        if (!headerProblems.isEmpty()) {
            throw new FieldRuleViolationException(ErrorCode.INVALID_CSV_HEADER,
                    "The header row is invalid; required columns: " + String.join(", ", ProductCsv.REQUIRED), headerProblems);
        }
        int dataRows = rows.size() - 1;
        if (dataRows == 0) {
            throw new BusinessRuleViolationException(ErrorCode.INVALID_FILE, "The file has a header but no data rows");
        }
        if (dataRows > config.maxRows()) {
            throw new BusinessRuleViolationException(ErrorCode.TOO_MANY_ROWS,
                    "The file has %d data rows; the maximum is %d. Split it into several imports."
                            .formatted(dataRows, config.maxRows()));
        }
        Params params = new Params(dryRun, dataRows, sanitise(file.getOriginalFilename()));
        return jobs.submit(partnerId, JobType.PRODUCT_IMPORT, params,
                job -> store.write(JobFileStore.inputName(job.getPublicId()), bytes));
    }

    private static void checkDeclaredType(MultipartFile file) {
        String declared = file.getContentType();
        if (declared != null) {
            String base;
            try {
                base = MediaType.parseMediaType(declared).getType() + "/" + MediaType.parseMediaType(declared).getSubtype();
            } catch (IllegalArgumentException e) {
                base = "invalid";
            }
            if (!CSV_TYPES.contains(base.toLowerCase(Locale.ROOT))) {
                throw new BusinessRuleViolationException(ErrorCode.UNSUPPORTED_MEDIA_TYPE,
                        "The file part must be text/csv (got %s)".formatted(base));
            }
        }
        String name = file.getOriginalFilename();
        if (name != null && !name.isBlank() && !name.toLowerCase(Locale.ROOT).endsWith(".csv")) {
            throw new BusinessRuleViolationException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, "The file name must end in .csv");
        }
    }

    /** Decodes strictly: binary files (xlsx, images, ...) fail here rather than as garbage rows. */
    private static String strictUtf8(byte[] bytes) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            if (text.indexOf('\0') >= 0) {
                throw new CharacterCodingException();
            }
            return text.startsWith("﻿") ? text.substring(1) : text;     // Excel writes a BOM
        } catch (CharacterCodingException e) {
            throw new BusinessRuleViolationException(ErrorCode.INVALID_FILE,
                    "The file is not UTF-8 text; export it from your spreadsheet as \"CSV UTF-8\"");
        }
    }

    /** Keeps only the last path segment and harmless characters; display only. */
    static String sanitise(String original) {
        if (original == null) {
            return null;
        }
        String last = original.replace('\\', '/');
        last = last.substring(last.lastIndexOf('/') + 1);
        String clean = last.replaceAll("[^A-Za-z0-9._ -]", "_");
        return clean.length() > 100 ? clean.substring(0, 100) : clean;
    }
}
