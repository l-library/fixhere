package com.fixhere.identity;

import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {
    private final AccountAdminService service;

    public AccountController(AccountAdminService service) {
        this.service = service;
    }

    @GetMapping
    public List<AccountAdminService.AccountSummary> list() {
        return service.listAccounts();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AccountAdminService.AccountSummary create(
            @RequestBody AccountAdminService.CreateAccountRequest request) {
        return service.createAccount(request);
    }

    @PutMapping("/{id}/enabled")
    public AccountAdminService.AccountSummary setEnabled(@PathVariable UUID id,
            @RequestBody EnabledRequest request) {
        return service.setEnabled(id, request.enabled());
    }

    @PutMapping("/{id}/duties")
    public AccountAdminService.AccountSummary replaceDuties(@PathVariable UUID id,
            @RequestBody AccountAdminService.DutyUpdateRequest request) {
        return service.replaceDuties(id, request);
    }

    /** System admin resets another account's password; all of that account's sessions are invalidated. */
    @PostMapping("/{id}/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@PathVariable UUID id, @RequestBody PasswordResetRequest request) {
        service.resetPassword(id, request.newPassword());
    }

    public record EnabledRequest(boolean enabled) {}

    public record PasswordResetRequest(String newPassword) {}
}
