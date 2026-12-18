package com.fixhere.files;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.fixhere.config.ApiProblemException;
import com.fixhere.identity.IdentityService;

@RestController
@RequestMapping("/api/v1/files")
public class FileController {
    private final FileStorageService service;
    private final IdentityService identity;

    public FileController(FileStorageService service, IdentityService identity) {
        this.service = service;
        this.identity = identity;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public List<FileStorageService.FileView> upload(
            @RequestParam("files") List<MultipartFile> files) {
        return service.upload(files);
    }

    /** System admin removes expired unbound files; returns the number of files removed. */
    @PostMapping("/cleanup")
    public int cleanup() {
        return service.cleanupExpired();
    }

    @GetMapping("/{id}")
    public ResponseEntity<byte[]> download(@PathVariable UUID id) throws IOException {
        StoredFile file = service.requireDownloadable(id, identity.requireCurrentAccountId());
        var path = service.resolve(file);
        if (!Files.isRegularFile(path)) {
            throw new ApiProblemException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND",
                    "The stored file is missing.");
        }
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.getMediaType()))
                .header("X-Content-Type-Options", "nosniff")
                .body(Files.readAllBytes(path));
    }
}
