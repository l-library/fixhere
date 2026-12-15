package com.fixhere.tickets;

import java.util.UUID;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThat;

class TicketTest {
    private static final ValidatorFactory FACTORY = Validation.buildDefaultValidatorFactory();
    private static final Validator VALIDATOR = FACTORY.getValidator();

    @AfterAll
    static void closeValidator() {
        FACTORY.close();
    }

    @Test
    void creationSetsServerOwnedDefaultsAndPreservesBothDescriptions() {
        Ticket ticket = ticket("漏水", "原始输入", "确认后的描述", "图书馆入口");

        assertThat(ticket.getId()).isNotNull();
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.UNCLAIMED);
        assertThat(ticket.getPriority()).isEqualTo(TicketPriority.NORMAL);
        assertThat(ticket.getAssigneeId()).isNull();
        assertThat(ticket.getPendingRepairResultId()).isNull();
        assertThat(ticket.getOriginalDescription()).isEqualTo("原始输入");
        assertThat(ticket.getDescription()).isEqualTo("确认后的描述");
        assertThat(ticket.getCreatedAt()).isNotNull().isEqualTo(ticket.getUpdatedAt());
        assertThat(VALIDATOR.validate(ticket)).isEmpty();

        TicketEvent event = TicketEvent.submitted(ticket);
        assertThat(event.getType()).isEqualTo(TicketEventType.SUBMITTED);
        assertThat(event.getTicketId()).isEqualTo(ticket.getId());
        assertThat(event.getActorId()).isEqualTo(ticket.getReporterId());
        assertThat(event.getOccurredAt()).isEqualTo(ticket.getCreatedAt());
        assertThat(event.getFromStatus()).isNull();
        assertThat(event.getToStatus()).isEqualTo(TicketStatus.UNCLAIMED);
        assertThat(event.getPriority()).isEqualTo(TicketPriority.NORMAL);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n"})
    void requiredTextCannotBeMissingOrWhitespace(String text) {
        assertInvalidField(ticket(text, "原始", "描述", "位置"), "title");
        assertInvalidField(ticket("标题", text, "描述", "位置"), "originalDescription");
        assertInvalidField(ticket("标题", "原始", text, "位置"), "description");
        assertInvalidField(ticket("标题", "原始", "描述", text), "locationText");
    }

    @Test
    void textLimitsAcceptTheBoundaryAndRejectOneMoreCharacter() {
        assertThat(VALIDATOR.validate(ticket("题".repeat(100), "原".repeat(5000),
                "述".repeat(5000), "位".repeat(300)))).isEmpty();
        assertInvalidField(ticket("题".repeat(101), "原始", "描述", "位置"), "title");
        assertInvalidField(ticket("标题", "原".repeat(5001), "描述", "位置"), "originalDescription");
        assertInvalidField(ticket("标题", "原始", "述".repeat(5001), "位置"), "description");
        assertInvalidField(ticket("标题", "原始", "描述", "位".repeat(301)), "locationText");
    }

    @Test
    void repairDescriptionsAreRequiredAndBounded() {
        UUID ticketId = UUID.randomUUID();
        UUID technician = UUID.randomUUID();
        assertThat(VALIDATOR.validate(new RepairResult(ticketId, technician, "说".repeat(5000)))).isEmpty();
        assertThat(VALIDATOR.validate(new RepairResult(ticketId, technician, "说".repeat(5001)))).isNotEmpty();
        assertThat(VALIDATOR.validate(new RepairResult(ticketId, technician, "\t\n"))).isNotEmpty();
    }

    private static void assertInvalidField(Ticket ticket, String field) {
        assertThat(VALIDATOR.validate(ticket)).anyMatch(violation -> violation.getPropertyPath().toString().equals(field));
    }

    private static Ticket ticket(String title, String original, String description, String location) {
        return new Ticket(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), title, original, description, location);
    }
}
