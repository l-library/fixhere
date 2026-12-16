package com.fixhere.locations;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One optional relative-coordinate marker per area, bound to a map version. */
@Entity
@Table(name = "map_marker", schema = "fixhere")
public class MapMarker {
    @Id
    @Column(name = "area_id", nullable = false)
    private UUID areaId;

    @Column(name = "map_version", nullable = false)
    private int mapVersion;

    @Column(name = "x_ratio", nullable = false, precision = 6, scale = 5)
    private BigDecimal xRatio;

    @Column(name = "y_ratio", nullable = false, precision = 6, scale = 5)
    private BigDecimal yRatio;

    @Column(nullable = false)
    private boolean confirmed;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected MapMarker() {}

    public MapMarker(UUID areaId, int mapVersion, BigDecimal xRatio, BigDecimal yRatio,
                     boolean confirmed, Instant updatedAt) {
        this.areaId = areaId;
        this.mapVersion = mapVersion;
        this.xRatio = xRatio;
        this.yRatio = yRatio;
        this.confirmed = confirmed;
        this.updatedAt = updatedAt;
    }

    public void relocate(int mapVersion, BigDecimal xRatio, BigDecimal yRatio) {
        this.mapVersion = mapVersion;
        this.xRatio = xRatio;
        this.yRatio = yRatio;
        this.confirmed = true;
        this.updatedAt = Instant.now();
    }

    public void markUnconfirmed() {
        this.confirmed = false;
        this.updatedAt = Instant.now();
    }

    public UUID getAreaId() { return areaId; }
    public int getMapVersion() { return mapVersion; }
    public BigDecimal getxRatio() { return xRatio; }
    public BigDecimal getyRatio() { return yRatio; }
    public boolean isConfirmed() { return confirmed; }
    public Instant getUpdatedAt() { return updatedAt; }
}
