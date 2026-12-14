package com.fixhere.tickets;

import java.util.UUID;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@Testcontainers
@Transactional
class TicketPersistenceIT {
    @Container
    static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17.12-alpine")
            .withDatabaseName("fixhere").withUsername("fixhere");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
    }

    @Autowired TicketRepository tickets;
    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    void sharedTicketAndSubmissionEventRoundTripWithoutChangingOriginalInput() {
        Ticket ticket = persistTicket();
        TicketEvent event = TicketEvent.submitted(ticket);
        entityManager.persist(event);
        entityManager.flush();
        entityManager.clear();

        Ticket loaded = tickets.findById(ticket.getId()).orElseThrow();
        assertThat(loaded.getVersion()).isZero();
        assertThat(loaded.getStatus()).isEqualTo(TicketStatus.UNCLAIMED);
        assertThat(loaded.getPriority()).isEqualTo(TicketPriority.NORMAL);
        assertThat(loaded.getReporterId()).isEqualTo(ticket.getReporterId());
        assertThat(loaded.getAreaId()).isEqualTo(ticket.getAreaId());
        assertThat(loaded.getCategoryId()).isEqualTo(ticket.getCategoryId());
        assertThat(loaded.getOriginalDescription()).isEqualTo("原始描述");
        assertThat(loaded.getDescription()).isEqualTo("正式描述");
        assertThat(loaded.getCreatedAt()).isNotNull().isEqualTo(loaded.getUpdatedAt());
        TicketEvent loadedEvent = entityManager.find(TicketEvent.class, event.getId());
        assertThat(loadedEvent.getActorId()).isEqualTo(loaded.getReporterId());
        assertThat(loadedEvent.getType()).isEqualTo(TicketEventType.SUBMITTED);
    }

    @Test
    void resultsAreIndependentRecordsAndThePendingPointerCanSelectTheCurrentRound() {
        Ticket ticket = persistTicket();
        UUID technician = UUID.randomUUID();
        RepairResult first = new RepairResult(ticket.getId(), technician, "第一轮维修");
        RepairResult second = new RepairResult(ticket.getId(), technician, "退回后的第二轮维修");
        entityManager.persist(first);
        entityManager.persist(second);
        entityManager.flush();

        jdbc.update("""
                UPDATE fixhere.ticket SET status = 'PENDING_ACCEPTANCE', assignee_id = ?,
                    pending_repair_result_id = ? WHERE id = ?
                """, technician, second.getId(), ticket.getId());
        jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
        entityManager.clear();

        assertThat(tickets.findById(ticket.getId()).orElseThrow().getPendingRepairResultId()).isEqualTo(second.getId());
        assertThat(entityManager.find(RepairResult.class, first.getId()).getDescription()).isEqualTo("第一轮维修");
        assertThat(entityManager.find(RepairResult.class, second.getId()).getDescription()).isEqualTo("退回后的第二轮维修");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fixhere.repair_result WHERE ticket_id = ?",
                Integer.class, ticket.getId())).isEqualTo(2);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void deferredPointerAllowsTicketUpdateBeforeResultInsertAndChecksAtCommit() {
        UUID ticketId = new TransactionTemplate(transactionManager).execute(transaction -> {
            Ticket ticket = persistTicket();
            RepairResult result = new RepairResult(ticket.getId(), UUID.randomUUID(), "维修说明");
            // The pointer temporarily precedes the insert, as can happen during a JPA flush.
            jdbc.update("""
                    UPDATE fixhere.ticket SET status = 'PENDING_ACCEPTANCE', assignee_id = ?,
                        pending_repair_result_id = ? WHERE id = ?
                    """, result.getSubmittedById(), result.getId(), ticket.getId());
            entityManager.persist(result);
            entityManager.flush();
            return ticket.getId();
        });

        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM fixhere.ticket t JOIN fixhere.repair_result r
                    ON r.ticket_id = t.id AND r.id = t.pending_repair_result_id
                WHERE t.id = ?
                """, Integer.class, ticketId)).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void ticketAndSubmissionEventRollBackTogetherOnFailure() {
        Ticket ticket = newTicket();
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            tickets.save(ticket);
            entityManager.persist(TicketEvent.submitted(ticket));
            entityManager.flush();
            throw new IllegalStateException("simulated failure after flush");
        })).isInstanceOf(IllegalStateException.class).hasMessage("simulated failure after flush");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM fixhere.ticket WHERE id = ?",
                Integer.class, ticket.getId())).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fixhere.ticket_event WHERE ticket_id = ?",
                Integer.class, ticket.getId())).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "status = 'IN_PROGRESS'",
        "status = 'CLOSED'",
        "assignee_id = '00000000-0000-0000-0000-000000000001'",
        "pending_repair_result_id = '00000000-0000-0000-0000-000000000001'",
        "status = 'PENDING_ACCEPTANCE', assignee_id = '00000000-0000-0000-0000-000000000001'",
        "status = 'CANCELLED'",
        "priority = 'URGENT'",
        "version = -1",
        "title = ''",
        "title = E' \\t\\n'",
        "title = repeat('题', 101)",
        "original_description = ' '",
        "original_description = repeat('原', 5001)",
        "description = ' '",
        "description = repeat('述', 5001)",
        "location_text = ' '",
        "location_text = repeat('位', 301)"
    })
    void databaseRejectsInvalidTicketDataEvenWithoutBeanValidation(String assignments) {
        Ticket ticket = persistTicket();
        assertThatThrownBy(() -> jdbc.update("UPDATE fixhere.ticket SET " + assignments + " WHERE id = ?", ticket.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void pendingResultCannotBelongToAnotherTicket() {
        Ticket ticket = persistTicket();
        Ticket other = persistTicket();
        RepairResult otherResult = new RepairResult(other.getId(), UUID.randomUUID(), "其他工单的结果");
        entityManager.persist(otherResult);
        entityManager.flush();

        jdbc.update("""
                UPDATE fixhere.ticket SET status = 'PENDING_ACCEPTANCE', assignee_id = ?,
                    pending_repair_result_id = ? WHERE id = ?
                """, otherResult.getSubmittedById(), otherResult.getId(), ticket.getId());
        assertThatThrownBy(() -> jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ticket_pending_result_belongs_to_ticket");
    }

    @Test
    void nonexistentPendingResultIsRejected() {
        Ticket ticket = persistTicket();
        jdbc.update("""
                UPDATE fixhere.ticket SET status = 'PENDING_ACCEPTANCE', assignee_id = ?,
                    pending_repair_result_id = ? WHERE id = ?
                """, UUID.randomUUID(), UUID.randomUUID(), ticket.getId());
        assertThatThrownBy(() -> jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void eventCannotReferenceAnotherTicketsRepairResult() {
        Ticket ticket = persistTicket();
        Ticket other = persistTicket();
        RepairResult otherResult = new RepairResult(other.getId(), UUID.randomUUID(), "其他结果");
        entityManager.persist(otherResult);
        entityManager.flush();

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO fixhere.ticket_event (id, ticket_id, type, actor_id, occurred_at, repair_result_id)
                VALUES (?, ?, 'ACCEPTED', ?, now(), ?)
                """, UUID.randomUUID(), ticket.getId(), UUID.randomUUID(), otherResult.getId()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ticket_event_result_belongs_to_ticket");
    }

    @Test
    void staleDetachedTicketCannotOverwriteANewerVersion() {
        Ticket stale = persistTicket();
        entityManager.detach(stale);
        Ticket current = tickets.findById(stale.getId()).orElseThrow();
        // Exercise JPA versioning without adding a public state/priority setter.
        ReflectionTestUtils.setField(current, "priority", TicketPriority.HIGH);
        entityManager.flush();
        assertThat(current.getVersion()).isEqualTo(stale.getVersion() + 1);
        assertThat(current.getUpdatedAt()).isAfterOrEqualTo(current.getCreatedAt());
        entityManager.clear();

        assertThatThrownBy(() -> entityManager.merge(stale)).isInstanceOf(OptimisticLockException.class);
    }

    private Ticket persistTicket() {
        Ticket ticket = tickets.save(newTicket());
        entityManager.flush();
        return ticket;
    }

    private static Ticket newTicket() {
        return new Ticket(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "漏水", "原始描述", "正式描述", "图书馆入口");
    }
}
