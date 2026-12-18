package com.fixhere.tickets;

import static com.fixhere.tickets.ReportDtos.*;

import com.fixhere.ai.ReportAssistant;
import com.fixhere.tickets.ReportDirectory.Area;
import com.fixhere.tickets.ReportDirectory.Category;
import com.fixhere.tickets.ReportDirectory.Reporter;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
class ReportSuggestions {
    private final ReportCandidates tickets;
    private final ReportAssistant assistant;
    private final TicketLists lists;

    ReportSuggestions(ReportCandidates tickets, ReportAssistant assistant, TicketLists lists) {
        this.tickets = tickets;
        this.assistant = assistant;
        this.lists = lists;
    }

    Assistance forReport(AssistanceRequest form, Area area, Reporter reporter) {
        var candidates = tickets.candidates(area.id(), form.locationText());
        var options = reporter.categories().stream().map(c -> new ReportAssistant.Option(c.id(), c.name())).toList();
        var names = reporter.categories().stream().collect(Collectors.toMap(Category::id, Category::name));
        var snippets = candidates.stream().map(ticket -> candidate(ticket.getId(),
                names.getOrDefault(ticket.getCategoryId(), ""), ticket.getDescription(), ticket.getLocationText()))
                .toList();

        var result = assistant.suggest(new ReportAssistant.Input(form.originalDescription(), form.locationText(),
                area.name(), area.background(), options, snippets));
        // A ticket may close during inference. Recheck only suggestions from the original candidate set.
        var sent = snippets.stream().map(ReportAssistant.Candidate::id).collect(Collectors.toSet());
        var ids = result.matches().stream().map(ReportAssistant.Match::ticketId).filter(sent::contains).toList();
        var allowed = lists.openSummaries(reporter, area.id(), ids).stream()
                .collect(Collectors.toMap(Summary::id, Function.identity()));
        var matches = result.matches().stream().filter(m -> allowed.containsKey(m.ticketId()))
                .map(m -> new Match(allowed.get(m.ticketId()), m.reason())).toList();
        return new Assistance(result.available(), result.draft(), result.locationHint(), matches, result.matchingAvailable());
    }

    static ReportAssistant.Candidate candidate(UUID id, String category, String description, String location) {
        return new ReportAssistant.Candidate(id, (category + " " + description).strip(), location);
    }
}
