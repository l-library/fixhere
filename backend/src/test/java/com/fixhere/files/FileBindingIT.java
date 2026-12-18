package com.fixhere.files;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import com.fixhere.config.ApiProblemException;
import com.fixhere.identity.AccountPrincipal;
import com.fixhere.identity.IdentityService;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Real-PostgreSQL checks for A's attachment binding contract (SRS §4.2, AC-10/11/16,
 * ac-contract §10). Requires Docker; runs under {@code ./mvnw verify}.
 */
@SpringBootTest(properties = {"fixhere.ai.base-url=", "fixhere.ai.api-key=", "fixhere.bootstrap.admin.username="})
@Testcontainers
class FileBindingIT {
    @Container
    static final PostgreSQLContainer DATABASE = new PostgreSQLContainer("postgres:17.12-alpine")
            .withDatabaseName("fixhere").withUsername("fixhere");
    @TempDir static Path storage;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", DATABASE::getJdbcUrl);
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
        registry.add("fixhere.storage.directory", () -> storage.toString());
    }

    @Autowired FileStorageService service;
    @Autowired StoredFileRepository files;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @Autowired IdentityService identity;

    private UUID uploader;
    private UUID fileId;

    @BeforeEach
    void fixture() {
        uploader = UUID.randomUUID();
        fileId = UUID.randomUUID();
        // stored_file.uploader_id has an FK to fixhere.account, so create the uploader first.
        jdbc.update("""
                insert into fixhere.account(id,username,display_name,password_hash,created_at,updated_at)
                values (?,?,'上传者','unused',now(),now())
                """, uploader, "uploader_" + uploader);
        jdbc.update("""
                insert into fixhere.stored_file(id,storage_key,original_name,media_type,size_bytes,uploader_id,bound,created_at)
                values (?,?,'a.png','image/png',1024,?,false,now())
                """, fileId, fileId + ".png", uploader);
    }

    @Test
    void bindRequiresAnEnclosingWriteTransaction() {
        assertThatThrownBy(() -> service.requireBindable(fileId, uploader))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> service.bindFiles(List.of(fileId), uploader))
                .isInstanceOf(IllegalTransactionStateException.class);
        var readOnly = new TransactionTemplate(manager);
        readOnly.setReadOnly(true);
        assertThatThrownBy(() -> readOnly.executeWithoutResult(tx -> service.requireBindable(fileId, uploader)))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void bindIsVisibleAfterCommitAndRejectsASecondBind() {
        new TransactionTemplate(manager).executeWithoutResult(tx -> service.requireBindable(fileId, uploader));
        assertThat(files.findById(fileId).orElseThrow().isBound()).isTrue();

        assertThatThrownBy(() -> new TransactionTemplate(manager)
                .executeWithoutResult(tx -> service.requireBindable(fileId, uploader)))
                .isInstanceOf(ApiProblemException.class)
                .satisfies(failure -> assertThat(((ApiProblemException) failure).code())
                        .isEqualTo("VALIDATION_FAILED"));
    }

    @Test
    void failedBatchRollsBackEveryBinding() {
        UUID secondId = UUID.randomUUID();
        jdbc.update("""
                insert into fixhere.stored_file(id,storage_key,original_name,media_type,size_bytes,uploader_id,bound,created_at)
                values (?,?,'b.png','image/png',1024,?,false,now())
                """, secondId, secondId + ".png", uploader);

        assertThatThrownBy(() -> new TransactionTemplate(manager).executeWithoutResult(tx -> {
            service.bindFiles(List.of(fileId, secondId), uploader);
            throw new IllegalStateException("simulated failure after binding");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(files.findById(fileId).orElseThrow().isBound()).isFalse();
        assertThat(files.findById(secondId).orElseThrow().isBound()).isFalse();
    }

    @Test
    void fileRowLockIsHeldUntilOuterCommit() {
        new TransactionTemplate(manager).executeWithoutResult(tx -> {
            service.requireBindable(fileId, uploader);
            assertThatThrownBy(() -> separate().executeWithoutResult(other -> {
                jdbc.execute("set local lock_timeout='150ms'");
                jdbc.update("update fixhere.stored_file set bound=false where id=?", fileId);
            })).rootCause().isInstanceOf(SQLException.class)
                    .satisfies(cause -> assertThat(((SQLException) cause).getSQLState()).isEqualTo("55P03"));
        });
        assertThat(files.findById(fileId).orElseThrow().isBound()).isTrue();
    }

    @Test
    void concurrentBindsOfTheSameFileOnlyOneSucceeds() throws Exception {
        var barrier = new java.util.concurrent.CyclicBarrier(2);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> bindAfterBarrier(barrier));
            var second = pool.submit(() -> bindAfterBarrier(barrier));
            int successes = 0;
            for (var future : List.of(first, second)) {
                try {
                    future.get(10, java.util.concurrent.TimeUnit.SECONDS);
                    successes++;
                } catch (java.util.concurrent.ExecutionException expected) {
                    // The losing transaction fails on the already-bound check after acquiring the lock.
                }
            }
            assertThat(successes).isEqualTo(1);
            assertThat(files.findById(fileId).orElseThrow().isBound()).isTrue();
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void batchBindSeesTheCommittedStateAfterWaitingForTheRowLock() throws Exception {
        // Reproduces the reviewer's case: tx1 locks the row and binds but does not commit;
        // tx2 enters bindFiles, waits on the row lock, and must NOT reuse a stale cached
        // bound=false copy once tx1 commits ( regression in bindFiles size/bound reads ).
        var tx1Locked = new java.util.concurrent.CountDownLatch(1);
        var tx1Commit = new java.util.concurrent.CountDownLatch(1);
        var tx2Entered = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> new TransactionTemplate(manager).executeWithoutResult(tx -> {
                service.requireBindable(fileId, uploader); // holds row lock, bound=true, uncommitted
                tx1Locked.countDown();
                await(tx1Commit);
            }));

            assertThat(tx1Locked.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            var second = pool.submit(() -> {
                tx2Entered.countDown();
                new TransactionTemplate(manager).executeWithoutResult(
                        tx -> service.bindFiles(List.of(fileId), uploader));
                return null;
            });
            assertThat(tx2Entered.await(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            // Give tx2 a chance to block on lockOne before releasing tx1.
            java.lang.Thread.sleep(200);
            tx1Commit.countDown();

            first.get(10, java.util.concurrent.TimeUnit.SECONDS); // tx1 commits
            assertThatThrownBy(() -> second.get(10, java.util.concurrent.TimeUnit.SECONDS))
                    .isInstanceOf(java.util.concurrent.ExecutionException.class)
                    .hasRootCauseInstanceOf(ApiProblemException.class);
            assertThat(files.findById(fileId).orElseThrow().isBound()).isTrue();
        } finally {
            tx1Commit.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void cleanupAndBindingUseTheSameLockOrderAndPreserveNewlyBoundFiles() throws Exception {
        UUID admin = UUID.randomUUID();
        jdbc.update("""
                insert into fixhere.account(id,username,display_name,password_hash,created_at,updated_at)
                values (?,?,'管理员','unused',now(),now())
                """, admin, "admin_" + admin);
        jdbc.update("insert into fixhere.account_role values (?, 'SYSTEM_ADMIN')", admin);
        UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID high = UUID.fromString("80000000-0000-0000-0000-000000000002");
        for (UUID id : List.of(low, high)) {
            jdbc.update("""
                    insert into fixhere.stored_file(id,storage_key,original_name,media_type,size_bytes,uploader_id,bound,created_at)
                    values (?,?,'expired.png','image/png',10,?,false,?)
                    """, id, id + ".png", uploader,
                    java.sql.Timestamp.from(Instant.now().minusSeconds(id.equals(low) ? 8 * 86400 : 9 * 86400)));
        }
        // Candidate age order is deliberately the opposite of the shared UUID lock order.
        assertThat(files.findExpiredUnboundIds(Instant.now().minusSeconds(7 * 86400)))
                .containsExactly(high, low);
        var binderLocked = new CountDownLatch(1);
        var allowBinder = new CountDownLatch(1);
        var cleanupPid = new CompletableFuture<Integer>();
        var pool = Executors.newFixedThreadPool(2);
        try {
            var binder = pool.submit(() -> new TransactionTemplate(manager).executeWithoutResult(tx -> {
                jdbc.execute("set local lock_timeout='5s'");
                identity.lockAccountsForUpdate(List.of(uploader));
                files.lockOne(low).orElseThrow();
                binderLocked.countDown();
                await(allowBinder);
                service.bindFiles(List.of(high, low), uploader);
            }));
            assertThat(binderLocked.await(10, TimeUnit.SECONDS)).isTrue();
            var cleanup = pool.submit(() -> {
                var principal = new AccountPrincipal(admin, "admin", "unused", List.of());
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(principal, null, List.of()));
                try {
                    return new TransactionTemplate(manager).execute(tx -> {
                        jdbc.execute("set local lock_timeout='5s'");
                        cleanupPid.complete(jdbc.queryForObject("select pg_backend_pid()", Integer.class));
                        return service.cleanupExpired();
                    });
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
            int pid = cleanupPid.get(10, TimeUnit.SECONDS);
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
            boolean waiting = false;
            while (System.nanoTime() < deadline) {
                waiting = Boolean.TRUE.equals(jdbc.queryForObject(
                        "select cardinality(pg_blocking_pids(?)) > 0", Boolean.class, pid));
                if (waiting) break;
                Thread.sleep(20);
            }
            allowBinder.countDown();
            assertThat(waiting).as("cleanup must wait for the binder's first file lock").isTrue();
            binder.get(10, TimeUnit.SECONDS);
            assertThat(cleanup.get(10, TimeUnit.SECONDS)).isZero();
            assertThat(files.findById(low).orElseThrow().isBound()).isTrue();
            assertThat(files.findById(high).orElseThrow().isBound()).isTrue();
        } finally {
            allowBinder.countDown();
            pool.shutdownNow();
        }
    }

    private static void await(java.util.concurrent.CountDownLatch latch) {
        try {
            latch.await(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            java.lang.Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private Void bindAfterBarrier(java.util.concurrent.CyclicBarrier barrier) {
        try {
            barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
            new TransactionTemplate(manager).executeWithoutResult(tx -> service.requireBindable(fileId, uploader));
            return null;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private TransactionTemplate separate() {
        var tx = new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tx;
    }
}
