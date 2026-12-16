package com.fixhere.identity;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import java.sql.SQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"fixhere.ai.base-url=", "fixhere.ai.api-key=", "fixhere.bootstrap.admin.username="})
@Testcontainers
class IdentityConcurrencyIT {
    @Container
    static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17.12-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
    }

    @Autowired IdentityService identity;
    @Autowired AccountRepository accounts;
    @Autowired RepairPolicyRepository policies;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    private UUID account;

    @BeforeEach
    void fixture() {
        account = UUID.randomUUID();
        jdbc.update("""
                insert into fixhere.account(id,username,display_name,password_hash,created_at,updated_at)
                values (?,?,'锁测试','unused',now(),now())
                """, account, "lock_" + account);
        jdbc.update("insert into fixhere.account_role values (?,'TECHNICIAN')", account);
    }

    @Test
    void locksRejectMissingAndReadOnlyOuterTransactions() {
        assertThatThrownBy(() -> identity.lockAccountsForUpdate(List.of(account)))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> identity.lockActiveTicketLimitForRead())
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> identity.lockActiveReferences(UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOf(IllegalTransactionStateException.class);
        var readOnly = new TransactionTemplate(manager);
        readOnly.setReadOnly(true);
        assertThatThrownBy(() -> readOnly.executeWithoutResult(tx -> identity.lockAccountsForUpdate(List.of(account))))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void postLockProjectionSeesDisableDespiteAnAlreadyLoadedAccount() {
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            Account cached = accounts.findById(account).orElseThrow();
            assertThat(identity.findEnabledAccess(account)).isPresent();
            separate().executeWithoutResult(other -> jdbc.update("update fixhere.account set enabled=false where id=?", account));
            identity.lockAccountsForUpdate(List.of(account));
            assertThat(cached.isEnabled()).isTrue(); // Demonstrate that the stale entity still exists.
            assertThat(identity.findEnabledAccess(account)).isEmpty();
        });
    }

    @Test
    void postLockRolesAndScopesDoNotReuseLoadedCollections() {
        UUID area = UUID.randomUUID();
        UUID category = UUID.randomUUID();
        jdbc.update("insert into fixhere.area(id,name,created_at,updated_at) values (?,'区域',now(),now())", area);
        jdbc.update("insert into fixhere.repair_category(id,name,created_at,updated_at) values (?,'类别',now(),now())", category);
        jdbc.update("insert into fixhere.repair_scope values (?,?,?)", account, area, category);
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            assertThat(accounts.findById(account).orElseThrow().getRoles()).contains(Role.TECHNICIAN);
            assertThat(identity.findEnabledAccess(account).orElseThrow().repairScopes()).hasSize(1);
            separate().executeWithoutResult(other -> {
                jdbc.update("delete from fixhere.account_role where account_id=?", account);
                jdbc.update("delete from fixhere.repair_scope where account_id=?", account);
            });
            identity.lockAccountsForUpdate(List.of(account));
            var current = identity.findEnabledAccess(account).orElseThrow();
            assertThat(current.roles()).isEmpty();
            assertThat(current.repairScopes()).isEmpty();
        });
    }

    @Test
    void accountLockIsHeldUntilOuterCommitAndReleasedAfterwards() {
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            identity.lockAccountsForUpdate(List.of(account));
            assertThatThrownBy(() -> separate().executeWithoutResult(other -> {
                jdbc.execute("set local lock_timeout='150ms'");
                jdbc.update("update fixhere.account set enabled=false where id=?", account);
            })).rootCause().isInstanceOf(SQLException.class)
                    .satisfies(cause -> assertThat(((SQLException) cause).getSQLState()).isEqualTo("55P03"));
        });
        separate().executeWithoutResult(tx -> jdbc.update("update fixhere.account set enabled=false where id=?", account));
        assertThat(identity.findEnabledAccess(account)).isEmpty();
    }

    @Test
    void policyReadLockUsesFreshLimitAndBlocksConcurrentReduction() {
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            int old = policies.findById(true).orElseThrow().getActiveTicketLimit();
            separate().executeWithoutResult(other -> jdbc.update("update fixhere.repair_policy set active_ticket_limit=?", old + 1));
            assertThat(identity.lockActiveTicketLimitForRead()).isEqualTo(old + 1);
            assertThatThrownBy(() -> separate().executeWithoutResult(other -> {
                jdbc.execute("set local lock_timeout='150ms'");
                jdbc.update("update fixhere.repair_policy set active_ticket_limit=1");
            })).rootCause().isInstanceOf(SQLException.class)
                    .satisfies(cause -> assertThat(((SQLException) cause).getSQLState()).isEqualTo("55P03"));
        });
    }

    private TransactionTemplate separate() {
        var tx = new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tx;
    }
}
