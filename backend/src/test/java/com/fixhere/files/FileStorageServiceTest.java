package com.fixhere.files;

import com.fixhere.config.ApiProblemException;
import com.fixhere.identity.IdentityService;
import com.fixhere.locations.CampusMapRepository;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileStorageServiceTest {
    @Mock StoredFileRepository files;
    @Mock IdentityService identity;
    @Mock CampusMapRepository maps;
    @TempDir Path directory;
    private FileStorageService service;

    @BeforeEach
    void setup() {
        org.mockito.Mockito.lenient().when(identity.requireCurrentAccountId()).thenReturn(UUID.randomUUID());
        service = new FileStorageService(files, identity, maps, directory.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"jpeg", "png"})
    void existingImageFormatsStillUpload(String format) throws Exception {
        var bytes = new ByteArrayOutputStream();
        assertThat(ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), format, bytes)).isTrue();
        when(files.save(org.mockito.ArgumentMatchers.any(StoredFile.class))).thenAnswer(call -> call.getArgument(0));
        var upload = new MockMultipartFile("files", "image." + format, "image/" + format, bytes.toByteArray());
        assertThat(service.upload(List.of(upload))).singleElement()
                .satisfies(file -> assertThat(file.mediaType()).isEqualTo("image/" + format));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("damagedImages")
    void damagedWebpIsRejectedBeforeStorage(String name, byte[] data) throws Exception {
        var image = new MockMultipartFile("files", name + ".webp", "image/webp", data);
        assertThatThrownBy(() -> service.upload(List.of(image)))
                .isInstanceOfSatisfying(ApiProblemException.class, failure -> {
                    assertThat(failure.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(failure.code()).isEqualTo("VALIDATION_FAILED");
                });
        verifyNoInteractions(files);
        try (var stored = Files.list(directory)) {
            assertThat(stored).isEmpty();
        }
    }

    static Stream<Arguments> damagedImages() throws Exception {
        byte[] lossless = resource("lossless.webp");
        byte[] lossy = resource("lossy.webp");
        return Stream.of(
                Arguments.of("signature-only", Arrays.copyOf(lossless, 12)),
                Arguments.of("truncated-lossless-pixels", Arrays.copyOf(lossless, 25)),
                Arguments.of("truncated-lossy-pixels", Arrays.copyOf(lossy, 30)),
                Arguments.of("spoofed-extension", new byte[] {1, 2, 3, 4}));
    }

    @Test
    void oversizedWebpIsRejectedBeforePixelDecoding() throws Exception {
        byte[] image = resource("lossless.webp");
        // VP8L dimensions are 14-bit width/height minus one, following its 0x2f signature.
        assertThat(image[20]).isEqualTo((byte) 0x2f);
        ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN).putInt(21, (6000 - 1) << 14 | (8000 - 1));
        var upload = new MockMultipartFile("files", "oversized.webp", "image/webp", image);
        assertThatThrownBy(() -> service.upload(List.of(upload)))
                .isInstanceOf(ApiProblemException.class).hasMessageContaining("dimensions are too large");
        verifyNoInteractions(files);
    }

    @Test
    void uploadEnforcesUnboundQuotaAfterCleanup() throws Exception {
        UUID actor = UUID.randomUUID();
        org.mockito.Mockito.lenient().when(identity.requireCurrentAccountId()).thenReturn(actor);
        when(files.findExpiredUnboundIdsByUploader(any(), any())).thenReturn(List.of());
        when(files.sumUnboundBytes(actor)).thenReturn(FileStorageService.MAX_UNBOUND_BYTES);
        when(files.countUnbound(actor)).thenReturn((long) FileStorageService.MAX_UNBOUND_FILES);
        var bytes = new ByteArrayOutputStream();
        assertThat(ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", bytes)).isTrue();
        var valid = new MockMultipartFile("files", "image.png", "image/png", bytes.toByteArray());
        assertThatThrownBy(() -> service.upload(List.of(valid)))
                .isInstanceOf(ApiProblemException.class).hasMessageContaining("Too many unbound files");
        org.mockito.Mockito.verify(files, org.mockito.Mockito.never()).save(any());
    }

    @Test
    void cleanupRechecksBoundAfterLockAndSkipsRecentOrBoundFiles() {
        UUID staleId = UUID.randomUUID();
        UUID boundId = UUID.randomUUID();
        UUID recentId = UUID.randomUUID();
        java.time.Instant old = java.time.Instant.now().minus(java.time.Duration.ofDays(8));
        StoredFile stale = new StoredFile(staleId, "stale.png", "a.png", "image/png", 10L,
                UUID.randomUUID(), old);
        StoredFile bound = new StoredFile(boundId, "bound.png", "a.png", "image/png", 10L,
                UUID.randomUUID(), old);
        bound.markBound();
        StoredFile recent = new StoredFile(recentId, "recent.png", "a.png", "image/png", 10L,
                UUID.randomUUID(), java.time.Instant.now());
        when(identity.currentHasRole(com.fixhere.identity.Role.SYSTEM_ADMIN)).thenReturn(true);
        when(files.findExpiredUnboundIds(any())).thenReturn(List.of(staleId, boundId, recentId));
        when(files.lockOne(staleId)).thenReturn(java.util.Optional.of(stale));
        when(files.lockOne(boundId)).thenReturn(java.util.Optional.of(bound));
        when(files.lockOne(recentId)).thenReturn(java.util.Optional.of(recent));

        int removed = service.cleanupExpired();

        assertThat(removed).isEqualTo(1);
        org.mockito.Mockito.verify(files).delete(stale);
        org.mockito.Mockito.verify(files, org.mockito.Mockito.never()).delete(bound);
        org.mockito.Mockito.verify(files, org.mockito.Mockito.never()).delete(recent);
    }

    @Test
    void cleanupLocksInTheSameUuidOrderAsBindingNotCandidateAgeOrder() {
        UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID high = UUID.fromString("80000000-0000-0000-0000-000000000002");
        when(identity.currentHasRole(com.fixhere.identity.Role.SYSTEM_ADMIN)).thenReturn(true);
        when(files.findExpiredUnboundIds(any())).thenReturn(List.of(high, low));
        when(files.lockOne(low)).thenReturn(java.util.Optional.empty());
        when(files.lockOne(high)).thenReturn(java.util.Optional.empty());

        assertThat(service.cleanupExpired()).isZero();

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(files);
        order.verify(files).lockOne(low);
        order.verify(files).lockOne(high);
    }

    @Test
    void requireBindableLocksRowAndRejectsForeignOrAlreadyBoundFiles() {
        UUID uploader = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        StoredFile file = file(fileId, uploader, 100L, false);
        when(files.lockOne(fileId)).thenReturn(java.util.Optional.of(file));

        service.requireBindable(fileId, uploader);
        org.mockito.Mockito.verify(files).lockOne(fileId);
        assertThat(file.isBound()).isTrue();

        StoredFile foreign = file(UUID.randomUUID(), uploader, 100L, false);
        when(files.lockOne(foreign.getId())).thenReturn(java.util.Optional.of(foreign));
        assertThatThrownBy(() -> service.requireBindable(foreign.getId(), UUID.randomUUID()))
                .isInstanceOfSatisfying(ApiProblemException.class, failure -> {
                    assertThat(failure.status()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(failure.code()).isEqualTo("ACCESS_DENIED");
                });

        StoredFile bound = file(UUID.randomUUID(), uploader, 100L, true);
        when(files.lockOne(bound.getId())).thenReturn(java.util.Optional.of(bound));
        assertThatThrownBy(() -> service.requireBindable(bound.getId(), uploader))
                .isInstanceOfSatisfying(ApiProblemException.class, failure -> {
                    assertThat(failure.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(failure.code()).isEqualTo("VALIDATION_FAILED");
                });
    }

    @Test
    void bindFilesRejectsDuplicatesEmptyAndCombinedSizeOverLimit() {
        UUID actor = UUID.randomUUID();
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();

        assertThatThrownBy(() -> service.bindFiles(List.of(), actor))
                .isInstanceOf(ApiProblemException.class).hasMessageContaining("1 to 5");
        assertThatThrownBy(() -> service.bindFiles(List.of(a, a), actor))
                .isInstanceOf(ApiProblemException.class).hasMessageContaining("Duplicate");

        StoredFile bigA = file(a, actor, 60L * 1024 * 1024, false);
        StoredFile bigB = file(b, actor, 60L * 1024 * 1024, false);
        when(files.lockOne(a)).thenReturn(java.util.Optional.of(bigA));
        when(files.lockOne(b)).thenReturn(java.util.Optional.of(bigB));
        assertThatThrownBy(() -> service.bindFiles(List.of(a, b), actor))
                .isInstanceOf(ApiProblemException.class).hasMessageContaining("100 MiB");
        // Sizes are read from the locked entities, and no file is marked bound on rejection.
        org.mockito.Mockito.verify(files).lockOne(a);
        org.mockito.Mockito.verify(files).lockOne(b);
        assertThat(bigA.isBound()).isFalse();
        assertThat(bigB.isBound()).isFalse();
    }

    @Test
    void bindFilesLocksInAscendingFileIdOrder() {
        UUID actor = UUID.randomUUID();
        UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID high = UUID.fromString("00000000-0000-0000-0000-000000000002");
        StoredFile first = file(low, actor, 10L, false);
        StoredFile second = file(high, actor, 10L, false);
        when(files.lockOne(low)).thenReturn(java.util.Optional.of(first));
        when(files.lockOne(high)).thenReturn(java.util.Optional.of(second));

        service.bindFiles(List.of(high, low), actor);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(files);
        order.verify(files).lockOne(low);
        order.verify(files).lockOne(high);
        assertThat(first.isBound()).isTrue();
        assertThat(second.isBound()).isTrue();
    }

    @Test
    void bindFilesUsesLockedEntityStateNotCachedCopy() {
        // Regression: a stale findById copy in the first-level cache used to make
        // bindFiles read bound=false even after a concurrent commit had set it true.
        UUID actor = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        StoredFile locked = file(id, actor, 10L, true); // locked row after concurrent bind
        when(files.lockOne(id)).thenReturn(java.util.Optional.of(locked));

        // bindFiles must honour the locked entity's bound=true, not a stale cached copy.
        assertThatThrownBy(() -> service.bindFiles(List.of(id), actor))
                .isInstanceOf(ApiProblemException.class).hasMessageContaining("invalid");
    }

    @Test
    void requireBoundFileRejectsUnboundAndMissing() {
        UUID id = UUID.randomUUID();
        when(files.findById(id)).thenReturn(java.util.Optional.of(file(id, UUID.randomUUID(), 10L, false)));
        assertThatThrownBy(() -> service.requireBoundFile(id))
                .isInstanceOfSatisfying(ApiProblemException.class, failure ->
                        assertThat(failure.status()).isEqualTo(HttpStatus.NOT_FOUND));

        UUID missing = UUID.randomUUID();
        when(files.findById(missing)).thenReturn(java.util.Optional.empty());
        assertThatThrownBy(() -> service.requireBoundFile(missing))
                .isInstanceOf(ApiProblemException.class);
    }

    private static StoredFile file(UUID id, UUID uploader, long size, boolean bound) {
        StoredFile stored = new StoredFile(id, id + ".bin", "image.png", "image/png", size, uploader, java.time.Instant.now());
        if (bound) stored.markBound();
        return stored;
    }

    private static byte[] resource(String name) throws Exception {
        try (var input = FileStorageServiceTest.class.getResourceAsStream("/images/" + name)) {
            return input.readAllBytes();
        }
    }
}
