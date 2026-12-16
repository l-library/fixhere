package com.fixhere.tickets;

import java.time.Instant;
import java.util.UUID;

final class ReminderDtos {
    private ReminderDtos() {}

    record Reminder(UUID ticketId, String title, String areaName, String categoryName, TicketStatus status,
                    Instant stageStartedAt, Instant firstReminderAt, Instant lastReminderAt,
                    Instant nextReminderAt, int repeatMinutes) {}
}
