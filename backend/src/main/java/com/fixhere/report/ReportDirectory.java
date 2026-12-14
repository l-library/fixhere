package com.fixhere.report;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.Authentication;

/**
 * Campus integration point. Resolve the current session against active accounts and return
 * only enabled choices. An unknown/disabled account has no context. Never trust client IDs.
 */
public interface ReportDirectory {
    Optional<Reporter> resolve(Authentication session);

    record Reporter(UUID accountId, List<Area> areas, List<Category> categories) {}
    record Area(UUID id, String name, String background) {}
    record Category(UUID id, String name) {}
}
