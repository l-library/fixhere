package com.fixhere.identity;

import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;

/** Strict (area, category) qualification pair for the TECHNICIAN duty. */
@Entity
@IdClass(RepairScopeKey.class)
@Table(name = "repair_scope", schema = "fixhere")
public class RepairScope {
    @Id
    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Id
    @Column(name = "area_id", nullable = false)
    private UUID areaId;

    @Id
    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    protected RepairScope() {}

    public RepairScope(UUID accountId, UUID areaId, UUID categoryId) {
        this.accountId = accountId;
        this.areaId = areaId;
        this.categoryId = categoryId;
    }

    public UUID getAccountId() { return accountId; }
    public UUID getAreaId() { return areaId; }
    public UUID getCategoryId() { return categoryId; }
}
