package com.fixhere.tickets;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface ReportCandidates extends Repository<Ticket, UUID> {
    // Scope first, rank the entire area, then bound model input. Only fixed vocabulary tokens form regexes.
    @Query(value = """
            select * from fixhere.ticket where area_id = :areaId and status <> 'CLOSED'
            order by (:location <> '' and location_text = :location) desc,
                     (:places <> '' and (location_text ~ :places or description ~ :places)) desc,
                     (:faults <> '' and description ~ :faults) desc, created_at desc, id asc
            limit 20
            """, nativeQuery = true)
    List<Ticket> candidates(UUID areaId, String location, String places, String faults);

    @Query(value = """
            select * from fixhere.ticket
            where area_id = :areaId and status <> 'CLOSED' and id in (:ids)
            """, nativeQuery = true)
    List<Ticket> stillOpen(UUID areaId, List<UUID> ids);
}
