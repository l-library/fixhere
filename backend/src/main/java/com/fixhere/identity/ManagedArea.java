package com.fixhere.identity;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/** Areas an AREA_ADMIN duty holder may coordinate; not global repair rights. */
@Entity
@IdClass(ManagedAreaKey.class)
@Table(name = "managed_area", schema = "fixhere")
public class ManagedArea {
    @Id
    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Id
    @Column(name = "area_id", nullable = false)
    private UUID areaId;

    protected ManagedArea() {}

    public ManagedArea(UUID accountId, UUID areaId) {
        this.accountId = accountId;
        this.areaId = areaId;
    }

    public UUID getAccountId() { return accountId; }
    public UUID getAreaId() { return areaId; }
}
