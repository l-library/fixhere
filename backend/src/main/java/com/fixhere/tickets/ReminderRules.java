package com.fixhere.tickets;

/** Shared read-only expressions so ticket pages and reminders use the same stage timing. */
final class ReminderRules {
    private ReminderRules() {}

    static final String STAGE_STARTED = """
            case t.status
              when 'UNCLAIMED' then t.created_at
              when 'IN_PROGRESS' then coalesce((
                select max(e.occurred_at) from fixhere.ticket_event e
                where e.ticket_id=t.id
                  and e.type in ('CLAIMED', 'ASSIGNED', 'REASSIGNED', 'REJECTED')
              ), t.created_at)
              when 'PENDING_ACCEPTANCE' then (
                select r.created_at from fixhere.repair_result r
                where r.id=t.pending_repair_result_id
              )
            end
            """;

    static final String FIRST_REMINDER_AT = """
            case
              when t.status not in ('UNCLAIMED', 'IN_PROGRESS', 'PENDING_ACCEPTANCE') then null
              when not exists(select 1 from fixhere.area a where a.id=t.area_id and a.enabled)
                or not exists(select 1 from fixhere.repair_category c where c.id=t.category_id and c.enabled) then null
              else (""" + STAGE_STARTED + """
              ) + case t.status
                when 'UNCLAIMED' then interval '1 hour'
                when 'IN_PROGRESS' then interval '4 hours'
                when 'PENDING_ACCEPTANCE' then interval '24 hours'
              end
            end
            """;
}
