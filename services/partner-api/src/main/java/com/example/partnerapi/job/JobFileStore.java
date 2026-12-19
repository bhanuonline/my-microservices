package com.example.partnerapi.job;

import com.example.partnerapi.config.PartnerApiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Local-disk storage for job inputs and results.
 *
 * <p><b>File names never come from the client.</b> They are {@code <job-uuid>.<suffix>} with a
 * fixed suffix, validated again on every access, so path traversal ({@code ../../etc/passwd}
 * as an upload name) is impossible by construction. The client's original file name is only
 * echoed back in {@code Content-Disposition}, safely encoded.
 *
 * <p>Results are written to a temporary file and atomically moved into place, so a reader
 * never sees a half-written report. In a multi-instance deployment this class would be
 * replaced by object storage (S3 / GCS / Azure Blob) behind the same methods.
 */
@Component
public class JobFileStore {

    private static final Logger log = LoggerFactory.getLogger(JobFileStore.class);
    private static final Pattern SAFE_NAME = Pattern.compile("[0-9a-f-]{36}\\.(input|result)");

    private final Path root;

    /** @param properties supplies the storage directory */
    public JobFileStore(PartnerApiProperties properties) {
        this.root = Path.of(properties.jobs().storageDir()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(root);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot create job storage " + root, e);
        }
    }

    /**
     * @param jobId job
     * @return storage name of the uploaded input
     */
    public static String inputName(UUID jobId) {
        return jobId + ".input";
    }

    /**
     * @param jobId job
     * @return storage name of the generated result
     */
    public static String resultName(UUID jobId) {
        return jobId + ".result";
    }

    /**
     * Stores an upload.
     *
     * @param name  storage name
     * @param bytes content
     */
    public void write(String name, byte[] bytes) {
        try {
            Path tmp = Files.createTempFile(root, "upload-", ".tmp");
            Files.write(tmp, bytes);
            Files.move(tmp, resolve(name), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Callback writing a result. */
    @FunctionalInterface
    public interface Writer {
        /**
         * @param out stream to write to (closed by the store)
         * @throws IOException on write failure
         */
        void write(OutputStream out) throws IOException;
    }

    /**
     * Writes a result atomically: temp file → move.
     *
     * @param name   storage name
     * @param writer content producer
     * @return size in bytes
     */
    public long writeAtomically(String name, Writer writer) {
        Path tmp = null;
        try {
            tmp = Files.createTempFile(root, "result-", ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                writer.write(out);
            }
            long size = Files.size(tmp);
            Files.move(tmp, resolve(name), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return size;
        } catch (IOException e) {
            deleteQuietly(tmp);
            throw new UncheckedIOException(e);
        } catch (RuntimeException e) {
            deleteQuietly(tmp);
            throw e;
        }
    }

    /**
     * @param name storage name
     * @return stream over the stored file
     */
    public InputStream open(String name) {
        try {
            return Files.newInputStream(resolve(name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * @param name storage name
     * @return the file as a Spring resource (supports HTTP Range), or {@code null} if missing
     */
    public Resource resource(String name) {
        Path p = resolve(name);
        return Files.isReadable(p) ? new FileSystemResource(p) : null;
    }

    /** @param name storage name; missing files are ignored */
    public void delete(String name) {
        if (name != null) {
            deleteQuietly(resolve(name));
        }
    }

    private Path resolve(String name) {
        if (!SAFE_NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Illegal storage name");
        }
        Path p = root.resolve(name).normalize();
        if (!p.startsWith(root)) {                       // belt and braces
            throw new IllegalArgumentException("Illegal storage name");
        }
        return p;
    }

    private static void deleteQuietly(Path p) {
        if (p == null) {
            return;
        }
        try {
            Files.deleteIfExists(p);
        } catch (IOException e) {
            log.warn("Could not delete {}: {}", p.getFileName(), e.getMessage());
        }
    }
}
