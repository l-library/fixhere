package com.fixhere.tickets;

import static com.fixhere.tickets.ReportDtos.ReportPage;
import static com.fixhere.tickets.ReminderDtos.Reminder;

import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/reminders")
@Tag(name = "Reminders", description = "In-app overdue reminders for current workflow recipients.")
class ReminderController {
    private final ReminderService service;

    ReminderController(ReminderService service) {
        this.service = service;
    }

    @GetMapping
    ReportPage<Reminder> list(@RequestParam(defaultValue = "0") int page,
                              @RequestParam(defaultValue = "20") int size) {
        return service.list(page, size);
    }
}
