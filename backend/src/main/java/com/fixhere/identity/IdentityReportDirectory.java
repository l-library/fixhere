package com.fixhere.identity;

import com.fixhere.tickets.ReportDirectory;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

/** Connect reporting to live A grants; system administration never expands ticket access. */
@Component
public class IdentityReportDirectory implements ReportDirectory {
    private final IdentityService identity;
    private final JdbcClient jdbc;

    public IdentityReportDirectory(IdentityService identity, JdbcClient jdbc) {
        this.identity = identity;
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Reporter> resolve(Authentication session) {
        if (session == null || !session.isAuthenticated()
                || !(session.getPrincipal() instanceof AccountPrincipal principal)) return Optional.empty();
        return identity.findEnabledAccess(principal.getAccountId()).map(access -> {
            var areas = jdbc.sql("select id, name, background from fixhere.area where enabled order by name, id")
                    .query((rs, row) -> new Area(rs.getObject("id", UUID.class), rs.getString("name"),
                            rs.getString("background"))).list();
            var categories = jdbc.sql("select id, name from fixhere.repair_category where enabled order by name, id")
                    .query((rs, row) -> new Category(rs.getObject("id", UUID.class), rs.getString("name"))).list();
            var areaIds = areas.stream().map(Area::id).collect(Collectors.toSet());
            var categoryIds = categories.stream().map(Category::id).collect(Collectors.toSet());
            Set<RepairScope> scopes = access.roles().contains(Role.TECHNICIAN)
                    ? access.repairScopes().stream()
                        .filter(scope -> areaIds.contains(scope.areaId()) && categoryIds.contains(scope.categoryId()))
                        .map(scope -> new RepairScope(scope.areaId(), scope.categoryId())).collect(Collectors.toSet())
                    : Set.of();
            Set<UUID> managed = access.roles().contains(Role.AREA_ADMIN)
                    ? access.managedAreaIds().stream().filter(areaIds::contains).collect(Collectors.toSet()) : Set.of();
            return new Reporter(access.accountId(), areas, categories, scopes, managed);
        });
    }

    @Override
    public void lockAccountsForUpdate(Collection<UUID> accountIds) {
        identity.lockAccountsForUpdate(accountIds);
    }

    @Override
    public void lockActiveReferences(UUID areaId, UUID categoryId) {
        identity.lockActiveReferences(areaId, categoryId);
    }
}
