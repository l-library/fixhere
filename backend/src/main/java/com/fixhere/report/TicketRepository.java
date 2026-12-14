package com.fixhere.report;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface TicketRepository extends JpaRepository<Ticket, UUID> {
    Optional<Ticket> findByIdAndReporterId(UUID id, UUID reporterId);
    Page<Ticket> findByReporterIdOrderByCreatedAtDescIdDesc(UUID reporterId, Pageable page);

    // Rank the entire open area before bounding model input. Patterns contain only tokens
    // from the two fixed vocabularies in ReportSuggestions, never arbitrary user regex.
    @Query(value = """
            select * from fixhere.ticket where area_id = :areaId and status <> 'CLOSED'
            order by (location_text = :location and :location <> '') desc,
                     (location_text ~ :places or original_description ~ :places) desc,
                     (original_description ~ :faults) desc, created_at desc, id desc
            limit 20
            """, nativeQuery = true)
    List<Ticket> candidates(UUID areaId, String location, String places, String faults);

    @Query(value = """
            select t.* from fixhere.ticket_follow f join fixhere.ticket t on t.id = f.ticket_id
            where f.account_id = :accountId order by f.created_at desc, f.ticket_id desc
            """, countQuery = "select count(*) from fixhere.ticket_follow where account_id = :accountId",
            nativeQuery = true)
    Page<Ticket> following(UUID accountId, Pageable page);
}
