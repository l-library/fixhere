package com.fixhere.identity;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.fixhere.config.ApiProblemException;
import com.fixhere.locations.Area;
import com.fixhere.locations.AreaRepository;
import com.fixhere.locations.RepairCategory;
import com.fixhere.locations.RepairCategoryRepository;

/** Admin operations on accounts. Every write re-checks SYSTEM_ADMIN after locking. */
@Service
public class AccountAdminService {
    private final AccountRepository accounts;
    private final RepairScopeRepository scopes;
    private final ManagedAreaRepository managedAreas;
    private final AreaRepository areas;
    private final RepairCategoryRepository categories;
    private final IdentityService identity;
    private final PasswordEncoder encoder;

    public AccountAdminService(AccountRepository accounts, RepairScopeRepository scopes,
                               ManagedAreaRepository managedAreas, AreaRepository areas,
                               RepairCategoryRepository categories, IdentityService identity,
                               PasswordEncoder encoder) {
        this.accounts = accounts;
        this.scopes = scopes;
        this.managedAreas = managedAreas;
        this.areas = areas;
        this.categories = categories;
        this.identity = identity;
        this.encoder = encoder;
    }

    @Transactional(readOnly = true)
    public List<AccountSummary> listAccounts() {
        requireAdmin();
        return accounts.findAll().stream().sorted(Comparator.comparing(Account::getUsername))
                .map(this::toSummary).toList();
    }

    @Transactional
    public AccountSummary createAccount(CreateAccountRequest request) {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(adminId));
        requireAdmin();
        String username = request.username().trim();
        if (username.isBlank() || !username.matches("[A-Za-z0-9._-]{1,64}")) {
            throw invalid("Username must be 1-64 letters, digits, dot, underscore or hyphen.");
        }
        if (accounts.existsByUsername(username)) throw invalid("Username already exists.");
        if (request.password() == null || request.password().length() < 8) {
            throw invalid("Password must be at least 8 characters.");
        }
        String displayName = requireText(request.displayName(), 100, "Display name");
        validateReferences(request.roles(), request.scopes(), request.managedAreas());
        Instant now = Instant.now();
        Account account = accounts.save(new Account(UUID.randomUUID(), username, displayName,
                encoder.encode(request.password()), true, now, now, request.roles()));
        applyScopes(account.getId(), request.scopes(), request.managedAreas());
        return toSummary(account);
    }

    /** Self-service password change: requires the current password; invalidates all sessions. */
    @Transactional
    public void changeOwnPassword(String currentPassword, String newPassword) {
        UUID actorId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(java.util.List.of(actorId));
        Account account = findAccount(actorId);
        if (currentPassword == null || !encoder.matches(currentPassword, account.getPasswordHash())) {
            throw invalid("The current password is incorrect.");
        }
        validateNewPassword(newPassword, account);
        account.changePassword(encoder.encode(newPassword));
    }

    /** Admin reset of another account's password; does not require the target's current password. */
    @Transactional
    public void resetPassword(UUID accountId, String newPassword) {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(java.util.List.of(adminId, accountId));
        requireAdmin();
        if (adminId.equals(accountId)) {
            throw invalid("Use self-service password change to change your own password.");
        }
        Account account = findAccount(accountId);
        validateNewPassword(newPassword, account);
        account.changePassword(encoder.encode(newPassword));
    }

    private void validateNewPassword(String newPassword, Account account) {
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 64) {
            throw invalid("Password must be 8 to 64 characters.");
        }
        if (encoder.matches(newPassword, account.getPasswordHash())) {
            throw invalid("The new password must differ from the current one.");
        }
    }

    @Transactional
    public AccountSummary setEnabled(UUID accountId, boolean enabled) {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(adminId, accountId));
        requireAdmin();
        Account account = findAccount(accountId);
        if (enabled && adminId.equals(accountId) && !account.isEnabled()) {
            throw invalid("An administrator cannot re-enable their own disabled account here.");
        }
        if (!enabled && adminId.equals(accountId)) {
            throw invalid("An administrator cannot disable their own account.");
        }
        account.setEnabled(enabled);
        return toSummary(account);
    }

    @Transactional
    public AccountSummary replaceDuties(UUID accountId, DutyUpdateRequest request) {
        UUID adminId = identity.requireCurrentAccountId();
        identity.lockAccountsForUpdate(List.of(adminId, accountId));
        requireAdmin();
        Account account = findAccount(accountId);
        validateReferences(request.roles(), request.scopes(), request.managedAreas());
        account.replaceRoles(request.roles());
        applyScopes(accountId, request.scopes(), request.managedAreas());
        return toSummary(account);
    }

    private void applyScopes(UUID accountId, Set<ScopeInput> repairScopes, Set<UUID> managedAreaIds) {
        scopes.deleteByAccountId(accountId);
        managedAreas.deleteByAccountId(accountId);
        scopes.flush();
        managedAreas.flush();
        repairScopes.forEach(scope -> scopes.save(new RepairScope(accountId, scope.areaId(), scope.categoryId())));
        managedAreaIds.forEach(areaId -> managedAreas.save(new ManagedArea(accountId, areaId)));
    }

    private void validateReferences(Collection<Role> roles, Collection<ScopeInput> repairScopes,
                                    Collection<UUID> managedAreaIds) {
        if (roles == null || repairScopes == null || managedAreaIds == null) {
            throw invalid("Roles, scopes and managed areas must be provided.");
        }
        if (roles.stream().anyMatch(java.util.Objects::isNull)) throw invalid("Unknown duty.");
        repairScopes.forEach(scope -> {
            if (scope == null || scope.areaId() == null || scope.categoryId() == null) {
                throw invalid("A repair scope must reference an area and a category.");
            }
            if (areas.findById(scope.areaId()).filter(Area::isEnabled).isEmpty()
                    || categories.findById(scope.categoryId()).filter(RepairCategory::isEnabled).isEmpty()) {
                throw invalid("A repair scope references an unknown or disabled area/category.");
            }
        });
        managedAreaIds.forEach(areaId -> {
            if (areaId == null || areas.findById(areaId).filter(Area::isEnabled).isEmpty()) {
                throw invalid("A managed area references an unknown or disabled area.");
            }
        });
    }

    private Account findAccount(UUID accountId) {
        return accounts.findById(accountId).orElseThrow(() -> invalid("Account does not exist."));
    }

    private void requireAdmin() {
        if (identity.currentHasRole(Role.SYSTEM_ADMIN)) return;
        throw new ApiProblemException(HttpStatus.FORBIDDEN, "ACCESS_DENIED", "System administrator duty required.");
    }

    private AccountSummary toSummary(Account account) {
        Set<ScopeInput> scopeInputs = scopes.findByAccountId(account.getId()).stream()
                .map(scope -> new ScopeInput(scope.getAreaId(), scope.getCategoryId()))
                .collect(java.util.stream.Collectors.toSet());
        return new AccountSummary(account.getId(), account.getUsername(), account.getDisplayName(),
                account.isEnabled(), account.getRoles(), scopeInputs,
                managedAreas.findByAccountId(account.getId()).stream()
                        .map(ManagedArea::getAreaId).collect(java.util.stream.Collectors.toSet()));
    }

    private static String requireText(String value, int max, String label) {
        if (value == null || value.isBlank() || value.length() > max) {
            throw invalid(label + " must be non-blank and at most " + max + " characters.");
        }
        return value.trim();
    }

    private static ApiProblemException invalid(String detail) {
        return new ApiProblemException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", detail);
    }

    public record ScopeInput(UUID areaId, UUID categoryId) {}

    public record CreateAccountRequest(String username, String displayName, String password,
                                       Set<Role> roles, Set<ScopeInput> scopes, Set<UUID> managedAreas) {}

    public record DutyUpdateRequest(Set<Role> roles, Set<ScopeInput> scopes, Set<UUID> managedAreas) {}

    public record AccountSummary(UUID id, String username, String displayName, boolean enabled,
                                 Set<Role> roles, Set<ScopeInput> scopes, Set<UUID> managedAreas) {}
}
