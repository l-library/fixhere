package com.fixhere.identity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import com.fixhere.locations.AreaRepository;
import com.fixhere.locations.RepairCategoryRepository;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class IdentityServiceTest {
    @Mock AccountRepository accounts;
    @Mock RepairScopeRepository scopes;
    @Mock ManagedAreaRepository managedAreas;
    @Mock RepairPolicyRepository policies;
    @Mock AreaRepository areas;
    @Mock RepairCategoryRepository categories;
    @InjectMocks IdentityService service;

    @Test
    void disabledAccountHasNoAccessProjection() {
        UUID id = UUID.randomUUID();
        Account disabled = account(id, false, Set.of(Role.SYSTEM_ADMIN));
        when(accounts.findById(id)).thenReturn(Optional.of(disabled));

        assertThat(service.findEnabledAccess(id)).isEmpty();
        verifyNoInteractions(scopes, managedAreas);
    }

    @Test
    void scopesStayAsExactPairsWithoutCartesianExpansion() {
        UUID id = UUID.randomUUID();
        UUID areaA = UUID.randomUUID();
        UUID areaB = UUID.randomUUID();
        UUID categoryLight = UUID.randomUUID();
        UUID categoryWater = UUID.randomUUID();
        when(accounts.findById(id)).thenReturn(Optional.of(account(id, true, Set.of(Role.TECHNICIAN))));
        when(scopes.findByAccountId(id)).thenReturn(List.of(
                new RepairScope(id, areaA, categoryLight), new RepairScope(id, areaB, categoryWater)));
        when(managedAreas.findByAccountId(id)).thenReturn(List.of());

        AccountAccess access = service.findEnabledAccess(id).orElseThrow();
        assertThat(access.repairScopes()).containsExactlyInAnyOrder(
                new AccountAccess.RepairScopeView(areaA, categoryLight),
                new AccountAccess.RepairScopeView(areaB, categoryWater));
        assertThat(access.repairScopes()).hasSize(2);
    }

    @Test
    void accountLocksAreDeduplicatedAndOrdered() {
        UUID first = UUID.fromString("00000000-0000-0000-0000-000000000002");
        UUID second = UUID.fromString("00000000-0000-0000-0000-000000000001");
        when(accounts.lockOne(any())).thenReturn(Optional.of(first));

        service.lockAccountsForUpdate(List.of(second, first, first));

        ArgumentCaptor<UUID> captor = ArgumentCaptor.forClass(UUID.class);
        verify(accounts, times(2)).lockOne(captor.capture());
        assertThat(captor.getAllValues()).containsExactly(second, first);
    }

    private static Account account(UUID id, boolean enabled, Set<Role> roles) {
        Instant now = Instant.now();
        return new Account(id, "user" + id, "用户", "hash", enabled, now, now, roles);
    }
}
