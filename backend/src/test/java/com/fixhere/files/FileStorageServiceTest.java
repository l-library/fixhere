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
        when(identity.requireCurrentAccountId()).thenReturn(UUID.randomUUID());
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

    private static byte[] resource(String name) throws Exception {
        try (var input = FileStorageServiceTest.class.getResourceAsStream("/images/" + name)) {
            return input.readAllBytes();
        }
    }
}
