package com.fixhere.files;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.stream.ImageInputStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import com.fixhere.config.ApiProblemException;
import com.fixhere.identity.IdentityService;
import com.fixhere.identity.Role;
import com.fixhere.locations.CampusMapRepository;

/**
 * Controlled uploads: bytes stay outside the web root; only this service hands them out.
 * Media type is verified from content, never from the supplied filename or Content-Type.
 */
@Service
public class FileStorageService {
    static final long MAX_SINGLE_BYTES = 50L * 1024 * 1024;
    static final long MAX_BATCH_BYTES = 100L * 1024 * 1024;
    static final int MAX_FILES_PER_BATCH = 5;
    static final long MAX_PIXELS = 40_000_000L;
    // SRS 1.0: per-account unbound-file quota and a 7-day retention window.
    static final long MAX_UNBOUND_BYTES = 200L * 1024 * 1024;
    static final int MAX_UNBOUND_FILES = 20;
    static final java.time.Duration UNBOUND_RETENTION = java.time.Duration.ofDays(7);

    private final StoredFileRepository files;
    private final IdentityService identity;
    private final CampusMapRepository maps;
    private final Path directory;

    public FileStorageService(StoredFileRepository files, IdentityService identity,
                              CampusMapRepository maps,
                              @Value("${fixhere.storage.directory}") String directory) {
        this.files = files;
        this.identity = identity;
        this.maps = maps;
        this.directory = Paths.get(directory).toAbsolutePath().normalize();
    }

    @Transactional
    public List<FileView> upload(List<MultipartFile> uploads) {
        UUID uploaderId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(uploaderId));
        identity.requireCurrentAccountId();
        if (uploads == null || uploads.isEmpty() || uploads.size() > MAX_FILES_PER_BATCH) {
            throw invalid("A request must contain 1 to " + MAX_FILES_PER_BATCH + " images.");
        }
        long total = uploads.stream().mapToLong(MultipartFile::getSize).sum();
        if (total > MAX_BATCH_BYTES) throw invalid("Combined image size must not exceed 100 MiB.");

        // Validate every image before touching storage or quota rows, so damaged content
        // fails without any repository interaction (and without writing partial bytes).
        List<String> mediaTypes = new ArrayList<>(uploads.size());
        for (MultipartFile upload : uploads) {
            if (upload.isEmpty() || upload.getSize() <= 0 || upload.getSize() > MAX_SINGLE_BYTES) {
                throw invalid("Each image must be non-empty and at most 50 MiB.");
            }
            mediaTypes.add(detectMediaType(upload));
            verifyImage(upload);
        }

        // Expire this uploader's stale unbound files first, then check the remaining quota.
        cleanupExpiredForUploader(uploaderId);
        long existingBytes = files.sumUnboundBytes(uploaderId);
        long existingCount = files.countUnbound(uploaderId);
        if (existingCount + uploads.size() > MAX_UNBOUND_FILES) {
            throw invalid("Too many unbound files; bind or wait for cleanup before uploading more.");
        }
        if (existingBytes + total > MAX_UNBOUND_BYTES) {
            throw invalid("Unbound file quota of 200 MiB exceeded; bind or wait for cleanup.");
        }

        List<FileView> result = new ArrayList<>(uploads.size());
        try {
            Files.createDirectories(directory);
            for (int i = 0; i < uploads.size(); i++) {
                MultipartFile upload = uploads.get(i);
                String storageKey = UUID.randomUUID() + extension(mediaTypes.get(i));
                try (InputStream input = upload.getInputStream()) {
                    Files.copy(input, directory.resolve(storageKey));
                }

                StoredFile file = files.save(new StoredFile(UUID.randomUUID(), storageKey,
                        safeOriginalName(upload.getOriginalFilename()), mediaTypes.get(i), upload.getSize(),
                        uploaderId, Instant.now()));
                result.add(toView(file));
            }
            return result;
        } catch (IOException e) {
            throw new ApiProblemException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                    "The uploaded file could not be stored.");
        }
    }

    /** Uploader, system admin, or the current campus-map image may be downloaded. */
    @Transactional(readOnly = true)
    public StoredFile requireDownloadable(UUID fileId, UUID requesterId) {
        StoredFile file = files.findById(fileId)
                .orElseThrow(() -> new ApiProblemException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND",
                        "File does not exist."));
        if (file.getUploaderId().equals(requesterId)) return file;
        if (identity.currentHasRole(Role.SYSTEM_ADMIN)) return file;
        if (maps.findCurrent().filter(map -> map.getFileId().equals(fileId)).isPresent()) return file;
        throw new ApiProblemException(HttpStatus.FORBIDDEN, "ACCESS_DENIED",
                "You do not have access to this file.");
    }

    public Path resolve(StoredFile file) {
        return directory.resolve(file.getStorageKey()).normalize();
    }

    /**
     * Admin-triggered cleanup of all expired unbound files. Locks the admin row first
     * (account-before-file order), then locks file rows in a deterministic order.
     */
    @Transactional
    public int cleanupExpired() {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(adminId));
        if (!identity.currentHasRole(Role.SYSTEM_ADMIN)) {
            throw new ApiProblemException(HttpStatus.FORBIDDEN, "ACCESS_DENIED",
                    "System administrator duty required.");
        }
        Instant cutoff = Instant.now().minus(UNBOUND_RETENTION);
        return deleteExpired(files.findExpiredUnboundIds(cutoff), cutoff);
    }

    private void cleanupExpiredForUploader(UUID uploaderId) {
        Instant cutoff = Instant.now().minus(UNBOUND_RETENTION);
        deleteExpired(files.findExpiredUnboundIdsByUploader(uploaderId, cutoff), cutoff);
    }

    /** Lock, re-check bound state after the lock, then delete; bytes removed only after commit. */
    private int deleteExpired(List<UUID> ids, Instant cutoff) {
        if (ids.isEmpty()) return 0;
        List<String> storageKeys = new ArrayList<>();
        // Match bindFiles' UUID order, regardless of candidate creation times.
        for (UUID id : ids.stream().sorted(Comparator.comparing(UUID::toString)).toList()) {
            StoredFile file = files.lockOne(id).orElse(null);
            if (file == null || file.isBound() || !file.getCreatedAt().isBefore(cutoff)) continue;
            files.delete(file);
            storageKeys.add(file.getStorageKey());
        }
        if (!storageKeys.isEmpty()
                && org.springframework.transaction.support.TransactionSynchronizationManager
                        .isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager
                    .registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            for (String key : storageKeys) {
                                try {
                                    Files.deleteIfExists(directory.resolve(key).normalize());
                                } catch (IOException ignored) {
                                    // Metadata is already gone; an orphaned byte file is harmless.
                                }
                            }
                        }
                    });
        }
        return storageKeys.size();
    }

    /**
     * A-to-B/C: bind one of the caller's own uploads, at most once, inside the caller's
     * write transaction. The file row is write-locked until commit so two concurrent
     * binds of the same file cannot both succeed. Callers must lock in ascending fileId
     * order (see {@link #bindFiles}) when binding more than one file.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void requireBindable(UUID fileId, UUID actorId) {
        requireWriteTransaction();
        bindLocked(files.lockOne(fileId).orElseThrow(() -> invalid("File reference is invalid.")), actorId);
    }

    /**
     * A-to-B/C: validate and bind a whole attachment batch in one call. Rejects an empty
     * or oversized list and duplicate IDs, then locks every file in ascending fileId
     * order BEFORE reading sizes or bound state. Locking first is essential: a prior
     * {@code findById} would leave a stale entity in the JPA first-level cache, so after
     * waiting on the row lock {@code lockOne} would return that stale copy and a
     * concurrently committed bind could be silently overwritten. All validation and row
     * locks share the caller's write transaction, so any failure rolls every binding back.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void bindFiles(Collection<UUID> fileIds, UUID actorId) {
        requireWriteTransaction();
        if (fileIds == null || fileIds.isEmpty() || fileIds.size() > MAX_FILES_PER_BATCH) {
            throw invalid("An attachment batch must contain 1 to " + MAX_FILES_PER_BATCH + " images.");
        }
        if (fileIds.stream().anyMatch(Objects::isNull)
                || fileIds.stream().distinct().count() != fileIds.size()) {
            throw invalid("Duplicate file references are not allowed.");
        }
        // Lock in a deterministic order before any entity read. The locked entities are
        // then guaranteed to reflect the committed state after any competing transaction.
        List<StoredFile> locked = fileIds.stream().sorted(Comparator.comparing(UUID::toString))
                .map(id -> files.lockOne(id).orElseThrow(() -> invalid("File reference is invalid.")))
                .toList();
        long total = locked.stream().mapToLong(StoredFile::getSizeBytes).sum();
        if (total > MAX_BATCH_BYTES) throw invalid("Combined attachment size must not exceed 100 MiB.");
        locked.forEach(file -> bindLocked(file, actorId));
    }

    private void bindLocked(StoredFile file, UUID actorId) {
        if (!file.getUploaderId().equals(actorId)) {
            throw new ApiProblemException(HttpStatus.FORBIDDEN, "ACCESS_DENIED",
                    "Only the uploader may bind this file.");
        }
        if (file.isBound()) throw invalid("File reference is invalid.");
        file.markBound();
    }

    /**
     * A-to-B/C: internal read after the caller has already applied ticket-level read
     * authorization. This deliberately performs no file-ownership check, so it must not
     * be exposed as a new public download route; it only reads a file already resolved
     * through a ticket. The row read is consistent within the caller's transaction.
     */
    @Transactional(readOnly = true)
    public StoredFile requireBoundFile(UUID fileId) {
        StoredFile file = files.findById(fileId)
                .orElseThrow(() -> new ApiProblemException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND",
                        "File does not exist."));
        if (!file.isBound()) {
            throw new ApiProblemException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND",
                    "File does not exist.");
        }
        return file;
    }

    private static void requireWriteTransaction() {
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isCurrentTransactionReadOnly()) {
            throw new org.springframework.transaction.IllegalTransactionStateException(
                    "A write transaction is required for file binding.");
        }
    }

    private static String detectMediaType(MultipartFile upload) {
        try (InputStream in = upload.getInputStream()) {
            byte[] head = in.readNBytes(12);
            if (head.length >= 3 && (head[0] & 0xff) == 0xff && (head[1] & 0xff) == 0xd8
                    && (head[2] & 0xff) == 0xff) return "image/jpeg";
            byte[] pngMagic = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
            if (head.length >= 8 && Arrays.equals(head, 0, 8, pngMagic, 0, 8)) return "image/png";
            if (head.length >= 12
                    && "RIFF".equals(new String(head, 0, 4, java.nio.charset.StandardCharsets.US_ASCII))
                    && "WEBP".equals(new String(head, 8, 4, java.nio.charset.StandardCharsets.US_ASCII))) {
                return "image/webp";
            }
        } catch (IOException e) {
            throw invalid("The uploaded image could not be read.");
        }
        throw invalid("Only JPEG, PNG and WebP images are accepted.");
    }

    private static void verifyImage(MultipartFile upload) {
        try (ImageInputStream stream = ImageIO.createImageInputStream(upload.getInputStream())) {
            if (stream == null) throw invalid("The image format could not be verified.");
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw invalid("The image format could not be verified.");
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                long width = reader.getWidth(0);
                long height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || width * height > MAX_PIXELS) {
                    throw invalid("The image dimensions are too large.");
                }
                // Decode only after bounding allocation; a valid header alone is not a valid image.
                reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw invalid("The image content could not be verified.");
        }
    }

    private static String extension(String mediaType) {
        return switch (mediaType) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            case "image/webp" -> ".webp";
            default -> throw new IllegalStateException("Unsupported verified media type.");
        };
    }

    private static String safeOriginalName(String name) {
        if (name == null || name.isBlank()) return "image";
        String clean = name.replace('\\', '/');
        clean = clean.substring(clean.lastIndexOf('/') + 1).trim();
        return clean.isEmpty() ? "image" : clean.substring(0, Math.min(clean.length(), 255));
    }

    private static FileView toView(StoredFile file) {
        return new FileView(file.getId(), file.getOriginalName(), file.getMediaType(), file.getSizeBytes());
    }

    private static ApiProblemException invalid(String detail) {
        return new ApiProblemException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", detail);
    }

    public record FileView(UUID id, String originalName, String mediaType, long sizeBytes) {}
}
