package com.fixhere.tickets;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

public interface TicketRepository extends Repository<Ticket, UUID> {
    Ticket save(Ticket ticket);
    Optional<Ticket> findById(UUID id);
}
