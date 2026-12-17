package com.fixhere.locations;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.fixhere.config.ApiProblemException;
import com.fixhere.files.StoredFile;
import com.fixhere.files.StoredFileRepository;
import com.fixhere.identity.IdentityService;
import com.fixhere.identity.Role;

/** A's location configuration. Writes lock the admin account before area/category rows. */
@Service
public class LocationService {
    private final AreaRepository areas;
    private final RepairCategoryRepository categories;
    private final CampusMapRepository maps;
    private final MapMarkerRepository markers;
    private final StoredFileRepository files;
    private final IdentityService identity;

    public LocationService(AreaRepository areas, RepairCategoryRepository categories,
                           CampusMapRepository maps, MapMarkerRepository markers,
                           StoredFileRepository files, IdentityService identity) {
        this.areas = areas;
        this.categories = categories;
        this.maps = maps;
        this.markers = markers;
        this.files = files;
        this.identity = identity;
    }

    @Transactional(readOnly = true)
    public List<Area> listAreas() {
        return areas.findAllByOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public List<RepairCategory> listCategories() {
        return categories.findAllByOrderByNameAsc();
    }

    @Transactional(readOnly = true)
    public MapView currentMap() {
        return maps.findCurrent().map(map -> new MapView(map.getVersion(), map.getFileId(),
                map.getUploadedAt(), map.getUploadedBy())).orElse(null);
    }

    @Transactional(readOnly = true)
    public List<MarkerView> listMarkers() {
        return markers.findAll().stream()
                .map(marker -> new MarkerView(marker.getAreaId(), marker.getMapVersion(),
                        marker.getxRatio(), marker.getyRatio(), marker.isConfirmed()))
                .toList();
    }

    @Transactional
    public Area createArea(AreaRequest request) {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(adminId));
        requireAdmin();
        String name = text(request.name(), 200, "Area name");
        String background = optionalText(request.background(), 2000, "Area background");
        boolean enabled = request.enabled() == null || request.enabled();
        Instant now = Instant.now();
        return areas.save(new Area(UUID.randomUUID(), name, background, enabled, now, now));
    }

    @Transactional
    public Area updateArea(UUID areaId, AreaRequest request) {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(adminId));
        requireAdmin();
        Area area = areas.findForUpdate(areaId).orElseThrow(() -> notFound("Area does not exist."));
        area.update(text(request.name(), 200, "Area name"),
                optionalText(request.background(), 2000, "Area background"),
                request.enabled() == null || request.enabled());
        return area;
    }

    @Transactional
    public RepairCategory createCategory(CategoryRequest request) {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(adminId));
        requireAdmin();
        Instant now = Instant.now();
        boolean enabled = request.enabled() == null || request.enabled();
        return categories.save(new RepairCategory(UUID.randomUUID(),
                text(request.name(), 100, "Category name"), enabled, now, now));
    }

    @Transactional
    public RepairCategory updateCategory(UUID categoryId, CategoryRequest request) {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(adminId));
        requireAdmin();
        RepairCategory category = categories.findForUpdate(categoryId)
                .orElseThrow(() -> notFound("Category does not exist."));
        category.update(text(request.name(), 100, "Category name"),
                request.enabled() == null || request.enabled());
        return category;
    }

    /** New map version makes every pre-existing marker unconfirmed until re-placed. */
    @Transactional
    public MapView uploadMap(UUID fileId) {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(adminId));
        requireAdmin();
        StoredFile file = files.lockOne(fileId).orElseThrow(() -> invalid("Uploaded map file does not exist."));
        if (file.getUploaderId() == null || !file.getUploaderId().equals(adminId)) {
            throw new ApiProblemException(HttpStatus.FORBIDDEN, "ACCESS_DENIED",
                    "Only the uploader may bind this file as the campus map.");
        }
        if (file.isBound()) throw invalid("Uploaded map file is already in use.");
        if (file.getSizeBytes() > 10L * 1024 * 1024) {
            throw invalid("The campus map image must not exceed 10 MiB.");
        }
        CampusMap current = maps.findForUpdate().orElseGet(() -> new CampusMap(true, 0, fileId,
                Instant.now(), adminId));
        int nextVersion = current.getVersion() + 1;
        markers.markPreviousVersionsUnconfirmed(nextVersion, Instant.now());
        CampusMap saved = maps.save(new CampusMap(true, nextVersion, fileId, Instant.now(), adminId));
        file.markBound();
        return new MapView(saved.getVersion(), saved.getFileId(), saved.getUploadedAt(), saved.getUploadedBy());
    }

    @Transactional
    public MarkerView setMarker(UUID areaId, MarkerRequest request) {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(adminId));
        requireAdmin();
        Area area = areas.findById(areaId).orElseThrow(() -> notFound("Area does not exist."));
        CampusMap map = maps.findCurrent().orElseThrow(() -> invalid("No campus map has been uploaded."));
        BigDecimal x = ratio(request.xRatio(), "xRatio");
        BigDecimal y = ratio(request.yRatio(), "yRatio");
        MapMarker marker = markers.findById(areaId).orElseGet(() -> new MapMarker(areaId,
                map.getVersion(), x, y, true, Instant.now()));
        marker.relocate(map.getVersion(), x, y);
        markers.save(marker);
        return new MarkerView(marker.getAreaId(), marker.getMapVersion(),
                marker.getxRatio(), marker.getyRatio(), marker.isConfirmed());
    }

    private void requireAdmin() {
        if (identity.currentHasRole(Role.SYSTEM_ADMIN)) return;
        throw new ApiProblemException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "System administrator duty required.");
    }

    private static String text(String value, int max, String label) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw invalid(label + " must be non-blank and at most " + max + " characters.");
        }
        return value.trim();
    }

    private static String optionalText(String value, int max, String label) {
        if (value == null) return null;
        if (value.length() > max) throw invalid(label + " must be at most " + max + " characters.");
        return value.isBlank() ? null : value.trim();
    }

    private static BigDecimal ratio(BigDecimal value, String label) {
        if (value == null || value.compareTo(BigDecimal.ZERO) < 0 || value.compareTo(BigDecimal.ONE) > 0
                || value.scale() > 5) {
            throw invalid(label + " must be within [0,1] with at most 5 decimal places.");
        }
        return value;
    }

    private static ApiProblemException invalid(String detail) {
        return new ApiProblemException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", detail);
    }

    private static ApiProblemException notFound(String detail) {
        return new ApiProblemException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", detail);
    }

    public record AreaRequest(String name, String background, Boolean enabled) {}
    public record CategoryRequest(String name, Boolean enabled) {}
    public record MarkerRequest(BigDecimal xRatio, BigDecimal yRatio) {}
    public record MapView(int version, UUID fileId, Instant uploadedAt, UUID uploadedBy) {}
    public record MarkerView(UUID areaId, int mapVersion, BigDecimal xRatio,
                             BigDecimal yRatio, boolean confirmed) {}
}
