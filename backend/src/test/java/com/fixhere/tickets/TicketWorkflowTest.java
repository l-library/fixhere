package com.fixhere.tickets;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TicketWorkflowTest {
    private static final UUID REPORTER = UUID.randomUUID();
    private static final UUID TECHNICIAN = UUID.randomUUID();
    private static final UUID OTHER_TECHNICIAN = UUID.randomUUID();
    private static final UUID ADMINISTRATOR = UUID.randomUUID();

    @Test
    void claimCapturesBeforeAndAfterWithoutChangingReportingFields() {
        Ticket ticket = ticket();
        TicketEvent event = ticket.claim(TECHNICIAN, 0);

        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.IN_PROGRESS);
        assertThat(ticket.getAssigneeId()).isEqualTo(TECHNICIAN);
        assertThat(ticket.getPendingRepairResultId()).isNull();
        assertThat(ticket.getOriginalDescription()).isEqualTo("原始描述");
        assertThat(ticket.getPriority()).isEqualTo(TicketPriority.NORMAL);
        assertEvent(event, ticket, TicketEventType.CLAIMED, TECHNICIAN,
                TicketStatus.UNCLAIMED, TicketStatus.IN_PROGRESS);
        assertThat(event.getPreviousAssigneeId()).isNull();
        assertThat(event.getAssigneeId()).isEqualTo(TECHNICIAN);
        assertThat(event.getRepairResultId()).isNull();
        // Only a persistence flush advances @Version; transitions must not increment it themselves.
        assertThat(ticket.getVersion()).isZero();
    }

    @Test
    void assignmentAndReassignmentCaptureEachAssigneeAndRequiredReason() {
        Ticket ticket = ticket();
        TicketEvent assigned = ticket.assign(ADMINISTRATOR, TECHNICIAN, "分配任务", 0);
        TicketEvent reassigned = ticket.assign(ADMINISTRATOR, OTHER_TECHNICIAN, "交接处理", 0);

        assertEvent(assigned, ticket, TicketEventType.ASSIGNED, ADMINISTRATOR,
                TicketStatus.UNCLAIMED, TicketStatus.IN_PROGRESS);
        assertThat(assigned.getPreviousAssigneeId()).isNull();
        assertThat(assigned.getAssigneeId()).isEqualTo(TECHNICIAN);
        assertThat(assigned.getReason()).isEqualTo("分配任务");
        assertEvent(reassigned, ticket, TicketEventType.REASSIGNED, ADMINISTRATOR,
                TicketStatus.IN_PROGRESS, TicketStatus.IN_PROGRESS);
        assertThat(reassigned.getPreviousAssigneeId()).isEqualTo(TECHNICIAN);
        assertThat(reassigned.getAssigneeId()).isEqualTo(OTHER_TECHNICIAN);
        assertThat(reassigned.getReason()).isEqualTo("交接处理");
        assertThat(ticket.getAssigneeId()).isEqualTo(OTHER_TECHNICIAN);
        assertRejected(ticket, IllegalArgumentException.class,
                () -> ticket.assign(ADMINISTRATOR, OTHER_TECHNICIAN, "不能转派给同一人", 0));
    }

    @Test
    void rejectionAndResubmissionKeepEarlierResultsAndRequireTheCurrentRound() {
        Ticket ticket = ticketAt(TicketStatus.IN_PROGRESS);
        RepairResult first = result(ticket, TECHNICIAN, "第一次维修");
        TicketEvent submitted = ticket.submitRepairResult(first, 0);
        assertEvent(submitted, ticket, TicketEventType.REPAIR_RESULT_SUBMITTED, TECHNICIAN,
                TicketStatus.IN_PROGRESS, TicketStatus.PENDING_ACCEPTANCE);
        assertThat(submitted.getRepairResultId()).isEqualTo(first.getId());
        assertThat(ticket.getPendingRepairResultId()).isEqualTo(first.getId());

        TicketEvent rejected = ticket.reject(REPORTER, first, "仍然漏水", 0);
        assertEvent(rejected, ticket, TicketEventType.REJECTED, REPORTER,
                TicketStatus.PENDING_ACCEPTANCE, TicketStatus.IN_PROGRESS);
        assertThat(rejected.getRepairResultId()).isEqualTo(first.getId());
        assertThat(rejected.getReason()).isEqualTo("仍然漏水");
        assertThat(ticket.getPendingRepairResultId()).isNull();
        assertThat(ticket.getAssigneeId()).isEqualTo(TECHNICIAN);

        RepairResult second = result(ticket, TECHNICIAN, "更换密封件");
        ticket.submitRepairResult(second, 0);
        assertRejected(ticket, IllegalArgumentException.class, () -> ticket.accept(REPORTER, first, null, 0));
        assertRejected(ticket, IllegalArgumentException.class, () -> ticket.reject(REPORTER, first, "旧结果", 0));
        TicketEvent accepted = ticket.accept(REPORTER, second, null, 0);
        assertEvent(accepted, ticket, TicketEventType.ACCEPTED, REPORTER,
                TicketStatus.PENDING_ACCEPTANCE, TicketStatus.CLOSED);
        assertThat(accepted.getRepairResultId()).isEqualTo(second.getId());
        assertThat(accepted.getPreviousAssigneeId()).isEqualTo(TECHNICIAN);
        assertThat(accepted.getAssigneeId()).isEqualTo(TECHNICIAN);
        assertThat(ticket.getPendingRepairResultId()).isNull();
        assertThat(ticket.getAssigneeId()).isEqualTo(TECHNICIAN);
        assertThat(first.getDescription()).isEqualTo("第一次维修");
        assertThat(second.getId()).isNotEqualTo(first.getId());
    }

    @ParameterizedTest
    @EnumSource(value = TicketStatus.class, names = "UNCLAIMED", mode = EnumSource.Mode.EXCLUDE)
    void claimRejectsEveryOtherState(TicketStatus state) {
        Ticket ticket = ticketAt(state);
        assertRejected(ticket, IllegalStateException.class, () -> ticket.claim(OTHER_TECHNICIAN, 0));
        assertThatThrownBy(() -> TicketEvent.submitted(ticket)).isInstanceOf(IllegalStateException.class);
    }

    @ParameterizedTest
    @EnumSource(value = TicketStatus.class, names = {"UNCLAIMED", "IN_PROGRESS"}, mode = EnumSource.Mode.EXCLUDE)
    void assignmentRejectsPendingAndClosedTickets(TicketStatus state) {
        Ticket ticket = ticketAt(state);
        assertRejected(ticket, IllegalStateException.class,
                () -> ticket.assign(ADMINISTRATOR, OTHER_TECHNICIAN, "重新分配", 0));
    }

    @ParameterizedTest
    @EnumSource(value = TicketStatus.class, names = "IN_PROGRESS", mode = EnumSource.Mode.EXCLUDE)
    void resultSubmissionRejectsEveryOtherState(TicketStatus state) {
        Ticket ticket = ticketAt(state);
        assertRejected(ticket, IllegalStateException.class,
                () -> ticket.submitRepairResult(result(ticket, TECHNICIAN, "维修说明"), 0));
    }

    @ParameterizedTest
    @EnumSource(value = TicketStatus.class, names = "PENDING_ACCEPTANCE", mode = EnumSource.Mode.EXCLUDE)
    void acceptanceAndRejectionRequirePendingState(TicketStatus state) {
        Ticket ticket = ticketAt(state);
        RepairResult result = result(ticket, TECHNICIAN, "维修说明");
        assertRejected(ticket, IllegalStateException.class, () -> ticket.accept(REPORTER, result, null, 0));
        assertRejected(ticket, IllegalStateException.class, () -> ticket.reject(REPORTER, result, "未修复", 0));
    }

    @Test
    void submitterCannotAcceptOrRejectEvenWhenAlsoTheReporter() {
        Ticket ticket = ticket();
        ticket.claim(REPORTER, 0);
        RepairResult result = result(ticket, REPORTER, "本人维修");
        ticket.submitRepairResult(result, 0);
        assertRejected(ticket, IllegalArgumentException.class, () -> ticket.accept(REPORTER, result, "叠加身份", 0));
        assertRejected(ticket, IllegalArgumentException.class, () -> ticket.reject(REPORTER, result, "叠加身份", 0));
    }

    @Test
    void resultsMustBelongToThisTicketAndItsCurrentAssignee() {
        Ticket ticket = ticketAt(TicketStatus.IN_PROGRESS);
        RepairResult foreign = result(ticket(), TECHNICIAN, "另一单结果");
        assertRejected(ticket, IllegalArgumentException.class, () -> ticket.submitRepairResult(foreign, 0));
        assertRejected(ticket, IllegalArgumentException.class,
                () -> ticket.submitRepairResult(result(ticket, OTHER_TECHNICIAN, "不是当前处理人"), 0));
        RepairResult current = pending(ticket);
        assertRejected(ticket, IllegalArgumentException.class, () -> ticket.accept(REPORTER, foreign, null, 0));
        assertRejected(ticket, IllegalArgumentException.class, () -> ticket.reject(REPORTER, foreign, "另一单", 0));
        assertThat(ticket.getPendingRepairResultId()).isEqualTo(current.getId());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n"})
    void requiredReasonsAndRepairDescriptionsRejectMissingOrBlankText(String text) {
        Ticket unclaimed = ticket();
        assertRejected(unclaimed, IllegalArgumentException.class,
                () -> unclaimed.assign(ADMINISTRATOR, TECHNICIAN, text, 0));
        Ticket working = ticketAt(TicketStatus.IN_PROGRESS);
        assertRejected(working, IllegalArgumentException.class,
                () -> working.submitRepairResult(result(working, TECHNICIAN, text), 0));
        RepairResult result = pending(working);
        assertRejected(working, IllegalArgumentException.class, () -> working.reject(REPORTER, result, text, 0));
        assertRejected(working, IllegalArgumentException.class, () -> working.accept(ADMINISTRATOR, result, text, 0));
    }

    @Test
    void textBoundariesAreCheckedBeforeMutatingTheTicket() {
        Ticket ticket = ticket();
        String tooLong = "理".repeat(1001);
        assertRejected(ticket, IllegalArgumentException.class,
                () -> ticket.assign(ADMINISTRATOR, TECHNICIAN, tooLong, 0));
        ticket.assign(ADMINISTRATOR, TECHNICIAN, "理".repeat(1000), 0);
        assertRejected(ticket, IllegalArgumentException.class,
                () -> ticket.submitRepairResult(result(ticket, TECHNICIAN, "述".repeat(5001)), 0));
        RepairResult result = result(ticket, TECHNICIAN, "述".repeat(5000));
        ticket.submitRepairResult(result, 0);
        assertRejected(ticket, IllegalArgumentException.class, () -> ticket.reject(REPORTER, result, tooLong, 0));
        assertRejected(ticket, IllegalArgumentException.class, () -> ticket.accept(REPORTER, result, tooLong, 0));
        ticket.reject(REPORTER, result, "理".repeat(1000), 0);
        RepairResult next = pending(ticket);
        TicketEvent accepted = ticket.accept(ADMINISTRATOR, next, "据".repeat(1000), 0);
        assertThat(accepted.getReason()).hasSize(1000);
    }

    @ParameterizedTest
    @ValueSource(longs = {-1, 1, Long.MAX_VALUE})
    void everyTransitionRejectsInvalidOrStaleVersions(long version) {
        Class<? extends Throwable> error = version < 0 ? IllegalArgumentException.class : IllegalStateException.class;
        Ticket unclaimed = ticket();
        assertRejected(unclaimed, error, () -> unclaimed.claim(TECHNICIAN, version));
        assertRejected(unclaimed, error, () -> unclaimed.assign(ADMINISTRATOR, TECHNICIAN, "指派", version));
        Ticket working = ticketAt(TicketStatus.IN_PROGRESS);
        assertRejected(working, error, () -> working.submitRepairResult(result(working, TECHNICIAN, "维修"), version));
        RepairResult result = pending(working);
        assertRejected(working, error, () -> working.accept(REPORTER, result, null, version));
        assertRejected(working, error, () -> working.reject(REPORTER, result, "退回", version));
    }

    @Test
    void missingActorsTargetsOrResultsCannotPartiallyChangeState() {
        Ticket ticket = ticket();
        assertRejected(ticket, NullPointerException.class, () -> ticket.claim(null, 0));
        assertRejected(ticket, NullPointerException.class, () -> ticket.assign(null, TECHNICIAN, "指派", 0));
        assertRejected(ticket, NullPointerException.class, () -> ticket.assign(ADMINISTRATOR, null, "指派", 0));
        ticket.claim(TECHNICIAN, 0);
        assertRejected(ticket, NullPointerException.class, () -> ticket.submitRepairResult(null, 0));
        RepairResult result = pending(ticket);
        assertRejected(ticket, NullPointerException.class, () -> ticket.accept(null, result, null, 0));
        assertRejected(ticket, NullPointerException.class, () -> ticket.accept(REPORTER, null, null, 0));
        assertRejected(ticket, NullPointerException.class, () -> ticket.reject(null, result, "退回", 0));
        assertRejected(ticket, NullPointerException.class, () -> ticket.reject(REPORTER, null, "退回", 0));
    }

    @Test
    void transientTicketsCannotPretendToHaveAStoredVersion() {
        Ticket transientTicket = new Ticket(REPORTER, UUID.randomUUID(), UUID.randomUUID(),
                "漏水", "原始描述", "正式描述", "图书馆入口");
        assertRejected(transientTicket, IllegalStateException.class, () -> transientTicket.claim(TECHNICIAN, 0));
    }

    private static Ticket ticket() {
        Ticket ticket = new Ticket(REPORTER, UUID.randomUUID(), UUID.randomUUID(),
                "漏水", "原始描述", "正式描述", "图书馆入口");
        // Stand in for JPA's initial version only; no production identity/authorization is mocked.
        ReflectionTestUtils.setField(ticket, "version", 0L);
        return ticket;
    }

    private static Ticket ticketAt(TicketStatus state) {
        Ticket ticket = ticket();
        if (state != TicketStatus.UNCLAIMED) ticket.claim(TECHNICIAN, 0);
        if (state == TicketStatus.PENDING_ACCEPTANCE || state == TicketStatus.CLOSED) {
            RepairResult result = pending(ticket);
            if (state == TicketStatus.CLOSED) ticket.accept(REPORTER, result, null, 0);
        }
        return ticket;
    }

    private static RepairResult result(Ticket ticket, UUID submitter, String description) {
        return new RepairResult(ticket.getId(), submitter, description);
    }

    private static RepairResult pending(Ticket ticket) {
        RepairResult result = result(ticket, TECHNICIAN, "维修说明");
        ticket.submitRepairResult(result, 0);
        return result;
    }

    private static void assertRejected(Ticket ticket, Class<? extends Throwable> type, Runnable action) {
        Object[] before = snapshot(ticket);
        assertThatThrownBy(action::run).isInstanceOf(type);
        assertThat(snapshot(ticket)).containsExactly(before);
    }

    private static Object[] snapshot(Ticket ticket) {
        return new Object[] {ticket.getStatus(), ticket.getAssigneeId(), ticket.getPendingRepairResultId(),
                ticket.getVersion(), ticket.getPriority(), ticket.getUpdatedAt()};
    }

    private static void assertEvent(TicketEvent event, Ticket ticket, TicketEventType type, UUID actor,
                                    TicketStatus before, TicketStatus after) {
        assertThat(event.getId()).isNotNull();
        assertThat(event.getTicketId()).isEqualTo(ticket.getId());
        assertThat(event.getType()).isEqualTo(type);
        assertThat(event.getActorId()).isEqualTo(actor);
        assertThat(event.getFromStatus()).isEqualTo(before);
        assertThat(event.getToStatus()).isEqualTo(after);
        assertThat(event.getOccurredAt()).isAfterOrEqualTo(ticket.getCreatedAt());
    }
}
