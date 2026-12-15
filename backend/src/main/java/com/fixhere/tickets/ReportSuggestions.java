package com.fixhere.tickets;

import static com.fixhere.tickets.ReportDtos.*;

import com.fixhere.ai.ReportAssistant;
import com.fixhere.tickets.ReportDirectory.Area;
import com.fixhere.tickets.ReportDirectory.Category;
import com.fixhere.tickets.ReportDirectory.Reporter;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
class ReportSuggestions {
    // Only whitelisted fault/location fragments from another person's report may leave the service.
    private static final Pattern FAULT = Pattern.compile(
            "灯管|路灯|照明|灯|水龙头|洗手池|水管|马桶|门锁|门|窗|桌|椅|空调|漏水|滴水|堵塞|漏电|闪烁|闪|不亮|不制冷|异响|破损|松动|断裂|坏");
    private static final Pattern PLACE = Pattern.compile(
            "[一二三四五六七八九十]{1,3}[楼层]|(?<![0-9])[0-9]{1,2}[楼层]|(?<![0-9])[0-9]{3,4}(?![0-9])|[东南西北][区侧门]|[左右]侧|入口|出口|门口|楼梯|走廊|卫生间|洗手间|大厅|窗边");

    private final ReportCandidates tickets;
    private final ReportAssistant assistant;
    private final TicketViews views;

    ReportSuggestions(ReportCandidates tickets, ReportAssistant assistant, TicketViews views) {
        this.tickets = tickets;
        this.assistant = assistant;
        this.views = views;
    }

    Assistance forReport(AssistanceRequest form, Area area, Reporter reporter) {
        String location = ReportAssistant.redact(form.locationText());
        String query = location + " " + ReportAssistant.redact(form.originalDescription());
        var candidates = tickets.candidates(area.id(), location, tokens(PLACE, query).replace(' ', '|'),
                tokens(FAULT, query).replace(' ', '|'));
        var options = reporter.categories().stream().map(c -> new ReportAssistant.Option(c.id(), c.name())).toList();
        var names = reporter.categories().stream().collect(Collectors.toMap(Category::id, Category::name));
        var snippets = candidates.stream().map(ticket -> {
            String text = ReportAssistant.redact(ticket.getDescription()) + " "
                    + ReportAssistant.redact(ticket.getLocationText());
            String category = names.getOrDefault(ticket.getCategoryId(), "");
            return new ReportAssistant.Candidate(ticket.getId(), (category + " " + tokens(FAULT, text)).strip(),
                    tokens(PLACE, text));
        }).toList();

        var result = assistant.suggest(new ReportAssistant.Input(form.originalDescription(), form.locationText(),
                area.name(), area.background(), options, snippets));
        var allowed = candidates.stream().collect(Collectors.toMap(Ticket::getId, Function.identity()));
        var matches = result.matches().stream().filter(m -> allowed.containsKey(m.ticketId()))
                .map(m -> new Match(views.summary(allowed.get(m.ticketId()), reporter), m.reason())).toList();
        return new Assistance(result.available(), result.draft(), result.locationHint(), matches, result.matchingAvailable());
    }

    private static String tokens(Pattern pattern, String text) {
        return pattern.matcher(text).results().map(MatchResult::group).distinct().limit(12)
                .collect(Collectors.joining(" "));
    }
}
