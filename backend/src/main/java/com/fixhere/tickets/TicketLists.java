package com.fixhere.tickets;

import static com.fixhere.ai.ReportAssistant.redact;
import static com.fixhere.tickets.ReportDtos.*;
import static com.fixhere.tickets.ReportFailure.invalid;

import com.fixhere.tickets.ReportDirectory.Reporter;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;

/** Only fixed SQL fragments can enter a query. Filter values are bound separately. */
@Component
class TicketLists {
    private static final String PRIORITY = "case t.priority when 'HIGH' then 2 when 'NORMAL' then 1 else 0 end";
    private static final String COLUMNS = "t.id, t.area_id, t.category_id, t.status, t.priority, t.created_at, t.updated_at";
    private static final String SUMMARY_COLUMNS = COLUMNS
            + ", t.title, t.description, t.location_text, f.ticket_id is not null as following";
    private static final String VIEWER_FOLLOW = "fixhere.ticket_follow f on f.ticket_id=t.id and f.account_id=:viewer";
    private static final Set<String> FILTERS = Set.of("page", "size", "priority", "status", "areaId",
            "categoryId", "createdFrom", "createdTo", "sort");

    private final JdbcClient jdbc;

    TicketLists(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    ReportPage<TicketListItem> mine(Reporter viewer, MultiValueMap<String, String> query) {
        return business(viewer, query, "mine");
    }

    ReportPage<TicketListItem> business(Reporter viewer, MultiValueMap<String, String> query, String view) {
        return page(viewer, query, view, COLUMNS + ", t.title, t.assignee_id, t.version, "
                + ReminderRules.FIRST_REMINDER_AT + " as first_reminder_at", (rs, row) -> {
            UUID area = rs.getObject("area_id", UUID.class), category = rs.getObject("category_id", UUID.class);
            Timestamp first = rs.getTimestamp("first_reminder_at");
            return new TicketListItem(rs.getObject("id", UUID.class), rs.getString("title"), area, category,
                    TicketStatus.valueOf(rs.getString("status")), TicketPriority.valueOf(rs.getString("priority")),
                    rs.getObject("assignee_id", UUID.class), rs.getLong("version"),
                    rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(),
                    first == null ? null : first.toInstant(), viewer.areaName(area), viewer.categoryName(category));
        });
    }

    ReportPage<Summary> summaries(Reporter viewer, MultiValueMap<String, String> query) {
        return page(viewer, query, "summaries", SUMMARY_COLUMNS, summaryMapper(viewer));
    }

    // Recheck availability after inference and read all follow flags in the same snapshot.
    List<Summary> openSummaries(Reporter viewer, UUID areaId, List<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        return jdbc.sql("select " + SUMMARY_COLUMNS + " from fixhere.ticket t left join " + VIEWER_FOLLOW
                        + " where t.area_id=:area and t.status <> 'CLOSED' and t.id in (:ids)")
                .param("viewer", viewer.accountId()).param("area", areaId).param("ids", ids)
                .query(summaryMapper(viewer)).list();
    }

    private static RowMapper<Summary> summaryMapper(Reporter viewer) {
        return (rs, row) -> {
            UUID area = rs.getObject("area_id", UUID.class), category = rs.getObject("category_id", UUID.class);
            return new Summary(rs.getObject("id", UUID.class), area, category,
                    TicketStatus.valueOf(rs.getString("status")), TicketPriority.valueOf(rs.getString("priority")),
                    rs.getTimestamp("created_at").toInstant(), rs.getTimestamp("updated_at").toInstant(),
                    redact(rs.getString("title")), redact(rs.getString("description")),
                    redact(rs.getString("location_text")), viewer.areaName(area),
                    viewer.categoryName(category), rs.getBoolean("following"));
        };
    }

    private <T> ReportPage<T> page(Reporter viewer, MultiValueMap<String, String> query, String view,
                                   String columns, RowMapper<T> mapper) {
        boolean summaries = view.equals("summaries");
        for (var key : query.keySet()) {
            if (!FILTERS.contains(key) && !(summaries && key.equals("following"))) throw invalid("query");
            if (!key.equals("sort") && query.get(key).size() > 1) throw invalid(key);
        }
        int page = number(query, "page", 0), size = number(query, "size", 20);
        int start = offset(page, size);
        var values = new HashMap<String, Object>();
        values.put("viewer", viewer.accountId());
        var from = new StringBuilder(" from fixhere.ticket t");
        if (summaries) {
            // A logged-in account may see the public fault projection only. The join never grants detail access.
            String join = switch (query.getFirst("following") == null ? "false" : query.getFirst("following")) {
                case "true" -> " join ";
                case "false" -> " left join ";
                default -> throw invalid("following");
            };
            from.append(join).append(VIEWER_FOLLOW).append(" where true");
        } else {
            from.append(" where ");
            switch (view) {
                case "mine" -> from.append("t.reporter_id=:viewer");
                case "assigned" -> from.append("t.assignee_id=:viewer");
                case "managed" -> {
                    if (viewer.managedAreaIds().isEmpty()) from.append("false");
                    else {
                        from.append("t.area_id in (:managedAreas)");
                        values.put("managedAreas", viewer.managedAreaIds());
                    }
                }
                case "pool" -> {
                    from.append("t.status='UNCLAIMED' and exists(select 1 from fixhere.area a where a.id=t.area_id and a.enabled)")
                            .append(" and exists(select 1 from fixhere.repair_category c where c.id=t.category_id and c.enabled) and (false");
                    int i = 0;
                    for (var scope : viewer.repairScopes()) {
                        from.append(" or (t.area_id=:scopeArea").append(i).append(" and t.category_id=:scopeCategory").append(i).append(")");
                        values.put("scopeArea" + i, scope.areaId());
                        values.put("scopeCategory" + i, scope.categoryId());
                        i++;
                    }
                    from.append(")");
                }
                default -> throw new IllegalArgumentException("Unknown business list.");
            }
        }

        filter(query, from, values, "status", "t.status", v -> TicketStatus.valueOf(v).name());
        filter(query, from, values, "priority", "t.priority", v -> TicketPriority.valueOf(v).name());
        filter(query, from, values, "areaId", "t.area_id", TicketLists::uuid);
        filter(query, from, values, "categoryId", "t.category_id", TicketLists::uuid);
        Instant lower = date(query, "createdFrom"), upper = date(query, "createdTo");
        if (lower != null && upper != null && !lower.isBefore(upper)) throw invalid("createdTo");
        if (lower != null) {
            from.append(" and t.created_at >= :lower");
            values.put("lower", Timestamp.from(lower));
        }
        if (upper != null) {
            from.append(" and t.created_at < :upper");
            values.put("upper", Timestamp.from(upper));
        }
        String order = orderBy(query.getOrDefault("sort", List.of("priority,desc", "createdAt,asc")));
        long count = jdbc.sql("select count(*)" + from).params(values).query(Long.class).single();
        var items = jdbc.sql("select " + columns + from + order + " limit :size offset :start")
                .params(values).param("size", size).param("start", start).query(mapper).list();
        return ReportPage.of(items, page, size, count);
    }

    static int offset(int page, int size) {
        if (size < 1 || size > 100) throw invalid("size");
        if (page < 0 || (long) size * page > Integer.MAX_VALUE) throw invalid("page");
        return page * size;
    }

    private static int number(MultiValueMap<String, String> query, String key, int fallback) {
        try {
            return query.containsKey(key) ? Integer.parseInt(query.getFirst(key)) : fallback;
        } catch (NumberFormatException e) {
            throw invalid(key);
        }
    }

    private static Instant date(MultiValueMap<String, String> query, String key) {
        if (!query.containsKey(key)) return null;
        try {
            Instant time = Instant.parse(query.getFirst(key));
            time.toEpochMilli(); // Reject values outside the JDBC timestamp range.
            return time;
        } catch (DateTimeParseException | ArithmeticException e) {
            throw invalid(key);
        }
    }

    private static UUID uuid(String value) {
        UUID id = UUID.fromString(value);
        if (!id.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
        return id;
    }

    private static void filter(MultiValueMap<String, String> query, StringBuilder sql, Map<String, Object> params,
                               String key, String column, Function<String, ?> parse) {
        if (!query.containsKey(key)) return;
        try {
            var values = new ArrayList<>();
            for (String value : query.getFirst(key).split(",", -1)) values.add(parse.apply(value));
            params.put(key, values);
            sql.append(" and ").append(column).append(" in (:").append(key).append(")");
        } catch (IllegalArgumentException e) {
            throw invalid(key);
        }
    }

    private static String orderBy(List<String> sort) {
        List<String> clauses = new ArrayList<>();
        for (String term : sort) {
            String[] pair = term.split(",", -1);
            if (pair.length != 2) throw invalid("sort");
            String column = switch (pair[0]) {
                case "priority" -> PRIORITY;
                case "createdAt" -> "t.created_at";
                case "updatedAt" -> "t.updated_at";
                default -> throw invalid("sort");
            };
            clauses.add(column + switch (pair[1]) {
                case "asc" -> " asc";
                case "desc" -> " desc";
                default -> throw invalid("sort");
            });
        }
        return " order by " + String.join(", ", clauses) + ", t.id asc";
    }
}
