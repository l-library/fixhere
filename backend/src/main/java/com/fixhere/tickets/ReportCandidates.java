package com.fixhere.tickets;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface ReportCandidates extends Repository<Ticket, UUID> {
    // Scope first, prefer an exact location, then bound model input.
    @Query(value = """
            select * from fixhere.ticket where area_id = :areaId and status <> 'CLOSED'
            order by (:location <> '' and location_text = :location) desc,
                     created_at desc, id asc
            limit 20
            """, nativeQuery = true)
    List<Ticket> candidates(UUID areaId, String location);
}
