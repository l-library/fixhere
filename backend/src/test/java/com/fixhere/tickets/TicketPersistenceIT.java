package com.fixhere.tickets;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
        UUID technician = account();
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
            RepairResult result = new RepairResult(ticket.getId(), account(), "维修说明");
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
        RepairResult otherResult = new RepairResult(other.getId(), account(), "其他工单的结果");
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
                """, account(), UUID.randomUUID(), ticket.getId());
        assertThatThrownBy(() -> jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void eventCannotReferenceAnotherTicketsRepairResult() {
        Ticket ticket = persistTicket();
        Ticket other = persistTicket();
        RepairResult otherResult = new RepairResult(other.getId(), account(), "其他结果");
        entityManager.persist(otherResult);
        entityManager.flush();

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO fixhere.ticket_event (id, ticket_id, type, actor_id, occurred_at, repair_result_id)
                VALUES (?, ?, 'ACCEPTED', ?, now(), ?)
                """, UUID.randomUUID(), ticket.getId(), account(), otherResult.getId()))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("ticket_event_result_belongs_to_ticket");
    }

    @Test
    void staleDetachedTicketCannotOverwriteANewerVersion() {
        Ticket stale = persistTicket();
        entityManager.detach(stale);
        Ticket current = tickets.findById(stale.getId()).orElseThrow();
        entityManager.persist(current.claim(account(), current.getVersion()));
        entityManager.flush();
        assertThat(current.getVersion()).isEqualTo(stale.getVersion() + 1);
        assertThat(current.getUpdatedAt()).isAfterOrEqualTo(current.getCreatedAt());
        entityManager.clear();

        assertThatThrownBy(() -> entityManager.merge(stale)).isInstanceOf(OptimisticLockException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void workflowCommitsIndependentRoundsVersionsAndEveryAuditSnapshot() {
        UUID technician = account();
        UUID replacement = account();
        UUID administrator = account();
        UUID ticketId = new TransactionTemplate(transactionManager).execute(transaction -> {
            Ticket ticket = persistTicket();
            entityManager.persist(TicketEvent.submitted(ticket));
            entityManager.persist(ticket.assign(administrator, technician, "安排维修", 0));
            entityManager.flush();
            assertThat(ticket.getVersion()).isEqualTo(1);

            RepairResult first = new RepairResult(ticket.getId(), technician, "第一轮维修");
            entityManager.persist(first);
            entityManager.persist(ticket.submitRepairResult(first, 1));
            entityManager.flush();
            assertThat(ticket.getVersion()).isEqualTo(2);
            assertThat(activeCount(technician)).isEqualTo(1);

            TicketEvent rejected = ticket.reject(ticket.getReporterId(), first, "仍需处理", 2);
            entityManager.persist(rejected);
            entityManager.flush();
            assertThat(ticket.getVersion()).isEqualTo(3);
            assertThat(activeCount(technician)).isEqualTo(1);

            TicketEvent reassigned = ticket.assign(administrator, replacement, "交接处理", 3);
            entityManager.persist(reassigned);
            entityManager.flush();
            assertThat(ticket.getVersion()).isEqualTo(4);
            assertThat(activeCount(technician)).isZero();
            assertThat(activeCount(replacement)).isEqualTo(1);

            RepairResult second = new RepairResult(ticket.getId(), replacement, "第二轮维修");
            entityManager.persist(second);
            entityManager.persist(ticket.submitRepairResult(second, 4));
            entityManager.flush();
            assertThat(ticket.getVersion()).isEqualTo(5);
            assertThat(activeCount(replacement)).isEqualTo(1);

            TicketEvent accepted = ticket.accept(administrator, second, "现场核验修复", 5);
            entityManager.persist(accepted);
            entityManager.flush();
            assertThat(ticket.getVersion()).isEqualTo(6);
            assertThat(activeCount(replacement)).isZero();
            entityManager.clear();

            assertThat(entityManager.find(RepairResult.class, first.getId()).getDescription()).isEqualTo("第一轮维修");
            assertThat(entityManager.find(RepairResult.class, second.getId()).getDescription()).isEqualTo("第二轮维修");
            TicketEvent loadedRejection = entityManager.find(TicketEvent.class, rejected.getId());
            assertThat(loadedRejection.getRepairResultId()).isEqualTo(first.getId());
            assertThat(loadedRejection.getFromStatus()).isEqualTo(TicketStatus.PENDING_ACCEPTANCE);
            assertThat(loadedRejection.getToStatus()).isEqualTo(TicketStatus.IN_PROGRESS);
            TicketEvent loadedReassignment = entityManager.find(TicketEvent.class, reassigned.getId());
            assertThat(loadedReassignment.getPreviousAssigneeId()).isEqualTo(technician);
            assertThat(loadedReassignment.getAssigneeId()).isEqualTo(replacement);
            assertThat(loadedReassignment.getReason()).isEqualTo("交接处理");
            TicketEvent loadedAcceptance = entityManager.find(TicketEvent.class, accepted.getId());
            assertThat(loadedAcceptance.getRepairResultId()).isEqualTo(second.getId());
            assertThat(loadedAcceptance.getReason()).isEqualTo("现场核验修复");
            return ticket.getId();
        });

        assertThat(jdbc.queryForObject("SELECT status FROM fixhere.ticket WHERE id = ?", String.class, ticketId))
                .isEqualTo("CLOSED");
        assertThat(jdbc.queryForObject("SELECT version FROM fixhere.ticket WHERE id = ?", Long.class, ticketId))
                .isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT pending_repair_result_id FROM fixhere.ticket WHERE id = ?",
                UUID.class, ticketId)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fixhere.repair_result WHERE ticket_id = ?",
                Integer.class, ticketId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fixhere.ticket_event WHERE ticket_id = ?",
                Integer.class, ticketId)).isEqualTo(7);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void ticketResultAndEventAllRollBackAfterAFlushedWorkflowFailure() {
        UUID technician = account();
        UUID ticketId = new TransactionTemplate(transactionManager).execute(transaction -> {
            Ticket ticket = persistTicket();
            entityManager.persist(ticket.claim(technician, 0));
            return ticket.getId();
        });

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            Ticket ticket = tickets.findById(ticketId).orElseThrow();
            RepairResult result = new RepairResult(ticketId, technician, "维修说明");
            entityManager.persist(result);
            entityManager.persist(ticket.submitRepairResult(result, ticket.getVersion()));
            entityManager.flush();
            throw new IllegalStateException("simulated workflow failure after flush");
        })).isInstanceOf(IllegalStateException.class).hasMessage("simulated workflow failure after flush");

        assertThat(jdbc.queryForObject("SELECT status FROM fixhere.ticket WHERE id = ?", String.class, ticketId))
                .isEqualTo("IN_PROGRESS");
        assertThat(jdbc.queryForObject("SELECT version FROM fixhere.ticket WHERE id = ?", Long.class, ticketId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT pending_repair_result_id FROM fixhere.ticket WHERE id = ?",
                UUID.class, ticketId)).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fixhere.repair_result WHERE ticket_id = ?",
                Integer.class, ticketId)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fixhere.ticket_event WHERE ticket_id = ?",
                Integer.class, ticketId)).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void competingTransactionsCannotCommitTwoClaimsOrALosingAuditEvent() throws Exception {
        UUID ticketId = new TransactionTemplate(transactionManager).execute(transaction -> persistTicket().getId());
        UUID firstActor = account();
        UUID secondActor = account();
        CyclicBarrier start = new CyclicBarrier(2);
        // This checks the aggregate's @Version backstop, not the not-yet-integrated A/C lock protocol.
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> raceClaim(ticketId, firstActor, start));
            var second = executor.submit(() -> raceClaim(ticketId, secondActor, start));
            assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        UUID winner = jdbc.queryForObject("SELECT assignee_id FROM fixhere.ticket WHERE id = ?", UUID.class, ticketId);
        assertThat(winner).isIn(firstActor, secondActor);
        assertThat(jdbc.queryForObject("SELECT version FROM fixhere.ticket WHERE id = ?", Long.class, ticketId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM fixhere.ticket_event WHERE ticket_id = ?",
                Integer.class, ticketId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT actor_id FROM fixhere.ticket_event WHERE ticket_id = ?",
                UUID.class, ticketId)).isEqualTo(winner);
    }

    private boolean raceClaim(UUID ticketId, UUID actorId, CyclicBarrier start) {
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
                Ticket ticket = tickets.findById(ticketId).orElseThrow();
                await(start);
                entityManager.persist(ticket.claim(actorId, ticket.getVersion()));
                entityManager.flush();
            });
            return true;
        } catch (OptimisticLockException | OptimisticLockingFailureException expected) {
            return false;
        }
    }

    private static void await(CyclicBarrier start) {
        try {
            start.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Claim race interrupted", exception);
        } catch (BrokenBarrierException | TimeoutException exception) {
            throw new IllegalStateException("Claim race did not synchronize", exception);
        }
    }

    private int activeCount(UUID assigneeId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM fixhere.ticket
                WHERE assignee_id = ? AND status IN ('IN_PROGRESS', 'PENDING_ACCEPTANCE')
                """, Integer.class, assigneeId);
    }

    private Ticket persistTicket() {
        Ticket ticket = tickets.save(newTicket());
        entityManager.flush();
        return ticket;
    }

    private UUID account() {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO fixhere.account(id, username, display_name, password_hash, enabled, created_at, updated_at)
                VALUES (?, ?, '测试账号', 'unused', true, now(), now())
                """, id, "test-" + id);
        return id;
    }

    private Ticket newTicket() {
        UUID area = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        jdbc.update("INSERT INTO fixhere.area(id,name,created_at,updated_at) VALUES (?, '测试区域',now(),now())", area);
        jdbc.update("INSERT INTO fixhere.repair_category(id,name,created_at,updated_at) VALUES (?, '测试类别',now(),now())", category);
        return new Ticket(account(), area, category,
                "漏水", "原始描述", "正式描述", "图书馆入口");
    }
}
