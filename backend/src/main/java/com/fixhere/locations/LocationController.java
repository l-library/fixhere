package com.fixhere.locations;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class LocationController {
    private final LocationService service;

    public LocationController(LocationService service) {
        this.service = service;
    }

    @GetMapping("/areas")
    public List<Area> areas() { return service.listAreas(); }

    @PostMapping("/areas")
    @ResponseStatus(HttpStatus.CREATED)
    public Area createArea(@RequestBody LocationService.AreaRequest request) {
        return service.createArea(request);
    }

    @PutMapping("/areas/{id}")
    public Area updateArea(@PathVariable UUID id, @RequestBody LocationService.AreaRequest request) {
        return service.updateArea(id, request);
    }

    @GetMapping("/categories")
    public List<RepairCategory> categories() { return service.listCategories(); }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    public RepairCategory createCategory(@RequestBody LocationService.CategoryRequest request) {
        return service.createCategory(request);
    }

    @PutMapping("/categories/{id}")
    public RepairCategory updateCategory(@PathVariable UUID id, @RequestBody LocationService.CategoryRequest request) {
        return service.updateCategory(id, request);
    }

    @GetMapping("/map")
    public ResponseEntity<LocationService.MapView> map() {
        var current = service.currentMap();
        return current == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(current);
    }

    @PostMapping("/map")
    public LocationService.MapView uploadMap(@RequestBody MapUploadRequest request) {
        return service.uploadMap(request.fileId());
    }

    @GetMapping("/markers")
    public List<LocationService.MarkerView> markers() { return service.listMarkers(); }

    @PutMapping("/areas/{id}/marker")
    public LocationService.MarkerView setMarker(@PathVariable UUID id,
                                                @RequestBody LocationService.MarkerRequest request) {
        return service.setMarker(id, request);
    }

    public record MapUploadRequest(UUID fileId) {}
}
