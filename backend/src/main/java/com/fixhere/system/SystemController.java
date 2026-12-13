package com.fixhere.system;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/system")
@Tag(name = "System", description = "Public infrastructure information; no user or location data")
public class SystemController {
    @GetMapping("/status")
    @Operation(summary = "Check the frontend-to-backend connection",
            description = "Reports the skeleton stage, not implementation of repair features. "
                    + "Database readiness is checked separately by Actuator readiness.")
    public SystemStatus status() {
        return new SystemStatus("FixHere", "v1", "SKELETON");
    }

    public record SystemStatus(String name, String apiVersion, String stage) {}
}
