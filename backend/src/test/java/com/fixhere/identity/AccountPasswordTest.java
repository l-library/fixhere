package com.fixhere.identity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import com.fixhere.config.ApiProblemException;
import com.fixhere.locations.AreaRepository;
import com.fixhere.locations.RepairCategoryRepository;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/** Password policy and credential-version behaviour (SRS 1.0 FR-01/AC-20). */
@ExtendWith(MockitoExtension.class)
class AccountPasswordTest {
    @Mock AccountRepository accounts;
    @Mock RepairScopeRepository scopes;
    @Mock ManagedAreaRepository managedAreas;
    @Mock AreaRepository areas;
    @Mock RepairCategoryRepository categories;
    @Mock IdentityService identity;

    private final PasswordEncoder encoder = new BCryptPasswordEncoder();
    private AccountAdminService service;
    private UUID accountId;
    private Account account;

    @BeforeEach
    void setup() {
        service = new AccountAdminService(accounts, scopes, managedAreas, areas, categories, identity, encoder);
        accountId = UUID.randomUUID();
        account = new Account(accountId, "user", "用户", encoder.encode("old-password"),
                true, Instant.now(), Instant.now(), List.of(Role.TECHNICIAN));
        lenient().when(identity.requireCurrentAccountId()).thenReturn(accountId);
        lenient().when(accounts.findById(accountId)).thenReturn(Optional.of(account));
    }

    @Test
    void changeOwnPasswordRequiresTheCurrentPassword() {
        assertThatThrownBy(() -> service.changeOwnPassword("wrong-password", "new-password"))
                .isInstanceOf(ApiProblemException.class).hasMessageContaining("current password is incorrect");
        assertThat(account.getCredentialsVersion()).isZero();
    }

    @Test
    void changeOwnPasswordRejectsTooShortTooLongAndSamePassword() {
        assertThatThrownBy(() -> service.changeOwnPassword("old-password", "short"))
                .isInstanceOf(ApiProblemException.class).hasMessageContaining("8 to 64");
        assertThatThrownBy(() -> service.changeOwnPassword("old-password", "x".repeat(65)))
                .isInstanceOf(ApiProblemException.class).hasMessageContaining("8 to 64");
        assertThatThrownBy(() -> service.changeOwnPassword("old-password", "old-password"))
                .isInstanceOf(ApiProblemException.class).hasMessageContaining("differ");
        assertThat(account.getCredentialsVersion()).isZero();
    }

    @Test
    void successfulChangeUpdatesHashAndIncrementsVersion() {
        service.changeOwnPassword("old-password", "new-password");
        assertThat(encoder.matches("new-password", account.getPasswordHash())).isTrue();
        assertThat(account.getCredentialsVersion()).isEqualTo(1L);
    }

    @Test
    void adminResetIncrementsVersionWithoutCurrentPassword() {
        UUID adminId = UUID.randomUUID();
        Account admin = new Account(adminId, "admin", "管理员", encoder.encode("x"),
                true, Instant.now(), Instant.now(), List.of(Role.SYSTEM_ADMIN));
        when(identity.requireCurrentAccountId()).thenReturn(adminId);
        when(identity.currentHasRole(Role.SYSTEM_ADMIN)).thenReturn(true);

        service.resetPassword(accountId, "reset-password");

        assertThat(encoder.matches("reset-password", account.getPasswordHash())).isTrue();
        assertThat(account.getCredentialsVersion()).isEqualTo(1L);
    }

    @Test
    void adminCannotResetTheirOwnPassword() {
        when(identity.currentHasRole(Role.SYSTEM_ADMIN)).thenReturn(true);

        assertThatThrownBy(() -> service.resetPassword(accountId, "reset-password"))
                .isInstanceOfSatisfying(ApiProblemException.class, failure -> {
                    assertThat(failure.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(failure.code()).isEqualTo("VALIDATION_FAILED");
                });
        assertThat(encoder.matches("old-password", account.getPasswordHash())).isTrue();
        assertThat(account.getCredentialsVersion()).isZero();
    }

    @Test
    void resetByNonAdminIsDenied() {
        UUID actor = UUID.randomUUID();
        Account plain = new Account(actor, "plain", "普通", encoder.encode("x"),
                true, Instant.now(), Instant.now(), List.of());
        when(identity.requireCurrentAccountId()).thenReturn(actor);
        when(identity.currentHasRole(Role.SYSTEM_ADMIN)).thenReturn(false);

        assertThatThrownBy(() -> service.resetPassword(accountId, "reset-password"))
                .isInstanceOfSatisfying(ApiProblemException.class, failure -> {
                    assertThat(failure.status()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(failure.code()).isEqualTo("ACCESS_DENIED");
                });
        assertThat(account.getCredentialsVersion()).isZero();
    }
}
