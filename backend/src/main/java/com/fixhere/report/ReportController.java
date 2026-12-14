package com.fixhere.report;

import static com.fixhere.report.ReportDtos.*;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/reports")
@Tag(name = "Reports", description = "Session required. Send the session CSRF token on POST and PUT.")
class ReportController {
    private final ReportService service;

    ReportController(ReportService service) {
        this.service = service;
    }

    @GetMapping("/csrf")
    @Operation(summary = "Obtain a session-bound CSRF token and its header name")
    Csrf csrf(CsrfToken token) {
        return new Csrf(token.getHeaderName(), token.getToken());
    }

    @GetMapping("/options")
    @Operation(summary = "List active reporting areas and repair categories")
    Options options(Authentication session) {
        return service.options(session);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Submit a report", description = "Validates current options and records the submission atomically. No AI required.")
    OwnTicket submit(Authentication session, @Valid @RequestBody Submission form) {
        return service.submit(session, form);
    }

    @GetMapping("/mine")
    @Operation(summary = "List my reports, newest first")
    ReportPage<OwnTicket> mine(Authentication session, @RequestParam(defaultValue = "0") int page,
                               @RequestParam(defaultValue = "20") int size) {
        return service.mine(session, page, size);
    }

    @GetMapping("/mine/{id}")
    @Operation(summary = "Read one of my reports and its conversation")
    Detail detail(Authentication session, @PathVariable UUID id) {
        return service.detail(session, id);
    }

    @PostMapping("/mine/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Append a reporter comment without changing status")
    Comment comment(Authentication session, @PathVariable UUID id, @Valid @RequestBody NewComment input) {
        return service.comment(session, id, input);
    }

    @GetMapping("/following")
    @Operation(summary = "List progress summaries only, without identities or private details")
    ReportPage<Summary> following(Authentication session, @RequestParam(defaultValue = "0") int page,
                                   @RequestParam(defaultValue = "20") int size) {
        return service.following(session, page, size);
    }

    @PutMapping("/following/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Follow progress idempotently; grants no additional access")
    void follow(Authentication session, @PathVariable UUID id) {
        service.follow(session, id);
    }

    @PostMapping("/assistance")
    @Operation(summary = "Suggest a draft and possible duplicates without saving a ticket",
            description = "Unavailable assistance returns available=false. The reporter decides what to adopt.")
    Assistance assist(Authentication session, @Valid @RequestBody AssistanceRequest form) {
        return service.assist(session, form);
    }
}
