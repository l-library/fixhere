package com.fixhere.identity;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.fixhere.config.ApiProblemException;

@RestController
@RequestMapping("/api/v1/system")
public class RepairPolicyController {
    private final RepairPolicyRepository policies;
    private final IdentityService identity;

    public RepairPolicyController(RepairPolicyRepository policies, IdentityService identity) {
        this.policies = policies;
        this.identity = identity;
    }

    @GetMapping("/repair-policy")
    public PolicyResponse get() {
        requireAdmin();
        return new PolicyResponse(currentPolicy().getActiveTicketLimit());
    }

    /** Lock order: policy row (exclusive) first, then the administrator account row. */
    @PutMapping("/repair-policy")
    @Transactional
    public PolicyResponse update(@RequestBody PolicyRequest request) {
        UUID adminId = identity.requireCurrentAccountId();
        RepairPolicy policy = policies.findForUpdate()
                .orElseThrow(() -> new IllegalStateException("Repair policy singleton is missing."));
        identity.lockAccountsForUpdate(List.of(adminId));
        requireAdmin();
        if (request == null || request.activeTicketLimit() <= 0) {
            throw new ApiProblemException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED",
                    "Active ticket limit must be a positive integer.");
        }
        policy.setActiveTicketLimit(request.activeTicketLimit());
        return new PolicyResponse(policy.getActiveTicketLimit());
    }

    private RepairPolicy currentPolicy() {
        return policies.findById(true)
                .orElseThrow(() -> new IllegalStateException("Repair policy singleton is missing."));
    }

    private void requireAdmin() {
        if (identity.currentHasRole(Role.SYSTEM_ADMIN)) return;
        throw new ApiProblemException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "System administrator duty required.");
    }

    public record PolicyRequest(int activeTicketLimit) {}
    public record PolicyResponse(int activeTicketLimit) {}
}
