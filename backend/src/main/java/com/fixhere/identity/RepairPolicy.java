package com.fixhere.identity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Singleton row; absence is a server configuration error, never a silent default. */
@Entity
@Table(name = "repair_policy", schema = "fixhere")
public class RepairPolicy {
    @Id
    @Column(name = "singleton", nullable = false)
    private boolean singleton;

    @Column(name = "active_ticket_limit", nullable = false)
    private int activeTicketLimit;

    protected RepairPolicy() {}

    public void setActiveTicketLimit(int activeTicketLimit) {
        if (activeTicketLimit <= 0) throw new IllegalArgumentException("Active ticket limit must be positive.");
        this.activeTicketLimit = activeTicketLimit;
    }

    public boolean isSingleton() { return singleton; }
    public int getActiveTicketLimit() { return activeTicketLimit; }
}
