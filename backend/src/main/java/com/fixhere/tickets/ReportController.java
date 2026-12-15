package com.fixhere.tickets;

import static com.fixhere.tickets.ReportDtos.*;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Reports", description = "Session required. Send the session CSRF token on POST, PUT and DELETE.")
class ReportController {
    private final ReportService service;

    ReportController(ReportService service) {
        this.service = service;
    }

    @GetMapping("/reports/csrf")
    Csrf csrf(Authentication session, CsrfToken token) {
        service.checkSession(session);
        return new Csrf(token.getHeaderName(), token.getToken());
    }

    @GetMapping("/reports/options")
    Options options(Authentication session) {
        return service.options(session);
    }

    @PostMapping("/tickets")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create the ticket and submission event atomically. No AI required.")
    TicketDetail submit(Authentication session, @Valid @RequestBody Submission form) {
        return service.submit(session, form);
    }

    @GetMapping("/tickets/mine")
    ReportPage<TicketListItem> mine(Authentication session, @RequestParam MultiValueMap<String, String> query) {
        return service.mine(session, query);
    }

    @GetMapping("/tickets/{id}")
    TicketDetail detail(Authentication session, @PathVariable UUID id) {
        return service.detail(session, id);
    }

    @GetMapping("/tickets/{id}/comments")
    ReportPage<Comment> comments(Authentication session, @PathVariable UUID id,
                                 @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return service.comments(session, id, page, size);
    }

    @PostMapping("/tickets/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    Comment comment(Authentication session, @PathVariable UUID id, @Valid @RequestBody NewComment input) {
        return service.comment(session, id, input);
    }

    @GetMapping("/ticket-summaries")
    @Operation(summary = "List safe progress summaries. Use following=true to limit to followed tickets.")
    ReportPage<Summary> summaries(Authentication session, @RequestParam MultiValueMap<String, String> query) {
        return service.summaries(session, query);
    }

    @GetMapping("/ticket-summaries/{id}")
    Summary summary(Authentication session, @PathVariable UUID id) {
        return service.summary(session, id);
    }

    @PutMapping("/tickets/{id}/follow")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void follow(Authentication session, @PathVariable UUID id) {
        service.follow(session, id, true);
    }

    @DeleteMapping("/tickets/{id}/follow")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unfollow(Authentication session, @PathVariable UUID id) {
        service.follow(session, id, false);
    }

    @PostMapping("/reports/assistance")
    @Operation(summary = "Request optional suggestions without saving the ticket")
    Assistance assist(Authentication session, @Valid @RequestBody AssistanceRequest form) {
        return service.assist(session, form);
    }
}
