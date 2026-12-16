package com.fixhere.tickets;

import static com.fixhere.tickets.MaintenanceDtos.*;
import static com.fixhere.tickets.ReportDtos.*;
import com.fixhere.identity.TechnicianOption;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/tickets")
@Tag(name = "Maintenance", description = "Live Session, CSRF and expectedVersion required for writes.")
class MaintenanceController {
    private final MaintenanceService service;
    MaintenanceController(MaintenanceService service) { this.service = service; }

    @GetMapping("/pool")
    ReportPage<TicketListItem> pool(@RequestParam MultiValueMap<String, String> query) { return service.list("pool", query); }
    @GetMapping("/assigned")
    ReportPage<TicketListItem> assigned(@RequestParam MultiValueMap<String, String> query) { return service.list("assigned", query); }
    @GetMapping("/managed")
    ReportPage<TicketListItem> managed(@RequestParam MultiValueMap<String, String> query) { return service.list("managed", query); }
    @GetMapping("/assignee-options")
    ReportPage<TechnicianOption> candidates(@RequestParam UUID areaId, @RequestParam UUID categoryId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.candidates(areaId, categoryId, page, size);
    }
    @PostMapping("/{id}/claim")
    State claim(@PathVariable UUID id, @Valid @RequestBody Claim input) { return service.claim(id, input); }
    @PostMapping("/{id}/assignments")
    State assign(@PathVariable UUID id, @Valid @RequestBody Assignment input) { return service.assign(id, input); }
    @PostMapping("/{id}/repair-results")
    @ResponseStatus(HttpStatus.CREATED)
    State repair(@PathVariable UUID id, @Valid @RequestBody Repair input) { return service.repair(id, input); }
    @PostMapping("/{id}/acceptance")
    State accept(@PathVariable UUID id, @Valid @RequestBody Acceptance input) { return service.accept(id, input); }
    @PatchMapping("/{id}/priority")
    State priority(@PathVariable UUID id, @Valid @RequestBody Priority input) { return service.priority(id, input); }
    @GetMapping("/{id}/repair-results")
    ReportPage<Result> results(@PathVariable UUID id, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) { return service.results(id, page, size); }
    @GetMapping("/{id}/attachments/{fileId}")
    ResponseEntity<byte[]> attachment(@PathVariable UUID id, @PathVariable UUID fileId) {
        var file = service.downloadAttachment(id, fileId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.mediaType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.originalName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(file.bytes());
    }
    @GetMapping("/{id}/events")
    ReportPage<Event> events(@PathVariable UUID id, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) { return service.events(id, page, size); }
}
