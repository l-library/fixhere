package com.fixhere.tickets;

import static com.fixhere.tickets.ReportDtos.*;

import com.fixhere.ai.DuplicateFeatures;
import com.fixhere.ai.ReportAssistant;
import com.fixhere.tickets.ReportDirectory.Area;
import com.fixhere.tickets.ReportDirectory.Category;
import com.fixhere.tickets.ReportDirectory.Reporter;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;

@Service
class ReportSuggestions {
    // Only whitelisted fault/location fragments from another person's report may leave the service.
    private static final Pattern FAULT = Pattern.compile(
            "灯管|路灯|照明|灯|水龙头|龙头|饮水台|饮水处|开关|洗手池|水管|管道|马桶|门锁|(?<![东南西北])门(?!口)|窗|桌|椅|空调|"
            + "卡死|卡住|拧不动|接不到水|出不了水|不出水|漏水|滴水|堵塞|漏电|闪烁|闪|不亮|不制冷|异响|破损|松动|断裂|坏");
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
        var snippets = candidates.stream().map(ticket -> candidate(ticket.getId(),
                names.getOrDefault(ticket.getCategoryId(), ""), ticket.getDescription(), ticket.getLocationText()))
                .toList();

        var result = assistant.suggest(new ReportAssistant.Input(form.originalDescription(), form.locationText(),
                area.name(), area.background(), options, snippets));
        // A ticket may close during inference. Recheck only suggestions from the original candidate set.
        var sent = candidates.stream().map(Ticket::getId).collect(Collectors.toSet());
        var ids = result.matches().stream().map(ReportAssistant.Match::ticketId).filter(sent::contains).toList();
        var open = ids.isEmpty() ? List.<Ticket>of() : tickets.stillOpen(area.id(), ids);
        var allowed = open.stream().collect(Collectors.toMap(Ticket::getId, Function.identity()));
        var matches = result.matches().stream().filter(m -> allowed.containsKey(m.ticketId()))
                .map(m -> new Match(views.summary(allowed.get(m.ticketId()), reporter), m.reason())).toList();
        return new Assistance(result.available(), result.draft(), result.locationHint(), matches, result.matchingAvailable());
    }

    static ReportAssistant.Candidate candidate(UUID id, String category, String description, String location) {
        String fault = ReportAssistant.redact(description);
        String place = ReportAssistant.redact(location);
        var features = new DuplicateFeatures(fault, place);
        String text = fault + " " + place;
        String summary = (category + " " + tokens(FAULT, text, features.faultHint())).strip();
        return new ReportAssistant.Candidate(id, summary, tokens(PLACE, text, features.placeHint()), features);
    }

    private static String tokens(Pattern pattern, String text) {
        return tokens(pattern, text, "");
    }

    private static String tokens(Pattern pattern, String text, String hints) {
        var terms = pattern.matcher(text).results().map(MatchResult::group);
        return Stream.concat(Stream.of(hints.split(" ")), terms)
                .filter(s -> !s.isEmpty()).distinct().limit(12).collect(Collectors.joining(" "));
    }
}
