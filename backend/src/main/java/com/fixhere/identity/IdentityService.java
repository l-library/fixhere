package com.fixhere.identity;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.fixhere.config.ApiProblemException;
import com.fixhere.locations.AreaRepository;
import com.fixhere.locations.RepairCategoryRepository;

/**
 * A-to-C integration surface. All lock helpers join the caller's write transaction;
 * none opens REQUIRES_NEW or commits on return.
 */
@Service
public class IdentityService {
    private final AccountRepository accounts;
    private final RepairScopeRepository scopes;
    private final ManagedAreaRepository managedAreas;
    private final RepairPolicyRepository policies;
    private final AreaRepository areas;
    private final RepairCategoryRepository categories;

    public IdentityService(AccountRepository accounts, RepairScopeRepository scopes,
                           ManagedAreaRepository managedAreas, RepairPolicyRepository policies,
                           AreaRepository areas, RepairCategoryRepository categories) {
        this.accounts = accounts;
        this.scopes = scopes;
        this.managedAreas = managedAreas;
        this.policies = policies;
        this.areas = areas;
        this.categories = categories;
    }

    /** The only trusted source of the caller's identity; client-supplied actorId is ignored. */
    public UUID requireCurrentAccountId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken
                || !(auth.getPrincipal() instanceof AccountPrincipal principal)
                || !accounts.existsByIdAndEnabledTrue(principal.getAccountId())) {
            throw new ApiProblemException(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED",
                    "The request is not permitted.");
        }
        return principal.getAccountId();
    }

    /** Current authorization of an enabled account; disabled or missing -> empty. */
    @Transactional(readOnly = true)
    public Optional<AccountAccess> findEnabledAccess(UUID accountId) {
        if (!accounts.existsByIdAndEnabledTrue(accountId)) return Optional.empty();
        Set<AccountAccess.RepairScopeView> scopeViews = scopes.findByAccountId(accountId).stream()
                .map(scope -> new AccountAccess.RepairScopeView(scope.getAreaId(), scope.getCategoryId()))
                .collect(Collectors.toSet());
        Set<UUID> managed = managedAreas.findByAccountId(accountId).stream()
                .map(ManagedArea::getAreaId).collect(Collectors.toSet());
        return Optional.of(new AccountAccess(accountId, accounts.findCurrentRoles(accountId), scopeViews, managed));
    }

    /** Exclusive locks on stable account rows in UUID order, including disabled rows. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockAccountsForUpdate(Collection<UUID> accountIds) {
        requireWriteTransaction();
        accountIds.stream().filter(java.util.Objects::nonNull).distinct()
                .sorted(Comparator.comparing(UUID::toString))
                .forEach(id -> accounts.lockOne(id).orElseThrow(() -> new ApiProblemException(
                        HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "An account reference is invalid.")));
    }

    /** Shared lock on the singleton policy row; missing row is a server error. */
    @Transactional(propagation = Propagation.MANDATORY)
    public int lockActiveTicketLimitForRead() {
        requireWriteTransaction();
        return policies.lockCurrentLimit()
                .orElseThrow(() -> new IllegalStateException("Repair policy singleton is missing."));
    }

    /** Shared locks: area first, then category; both must be enabled. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockActiveReferences(UUID areaId, UUID categoryId) {
        requireWriteTransaction();
        areas.lockActiveArea(areaId).orElseThrow(() -> new ApiProblemException(
                HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "The area reference is invalid or disabled."));
        categories.lockActiveCategory(categoryId).orElseThrow(() -> new ApiProblemException(
                HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "The category reference is invalid or disabled."));
    }

    private static void requireWriteTransaction() {
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
            throw new IllegalTransactionStateException("A write transaction is required for row locks.");
        }
    }

    /** Eligible technicians = enabled + TECHNICIAN + exact (area, category) pair. */
    @Transactional(readOnly = true)
    public Page<TechnicianOption> findEligibleTechnicians(UUID areaId, UUID categoryId, Pageable pageable) {
        return accounts.findEligibleTechnicians(areaId, categoryId, pageable);
    }

    /** Convenience for A's own controllers; C should use findEnabledAccess directly. */
    @Transactional(readOnly = true)
    public Optional<AccountAccess> currentAccess() {
        return findEnabledAccess(requireCurrentAccountId());
    }

    /** Non-empty set means the current account is enabled and holds the given duty. */
    public boolean currentHasRole(Role role) {
        return currentAccess().map(access -> access.roles().contains(role)).orElse(false);
    }

    public Set<Role> currentRoles() {
        return currentAccess().map(AccountAccess::roles).orElseGet(LinkedHashSet::new);
    }

    public List<UUID> currentManagedAreas() {
        return currentAccess().map(access -> List.copyOf(access.managedAreaIds())).orElseGet(List::of);
    }
}
