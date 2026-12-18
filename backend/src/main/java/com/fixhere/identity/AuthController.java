package com.fixhere.identity;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import com.fixhere.config.ApiProblemException;
import org.springframework.http.HttpStatus;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository contextRepository;
    private final CsrfTokenRepository csrfRepository;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final IdentityService identity;
    private final AccountRepository accounts;
    private final AccountAdminService accountAdmin;

    public AuthController(AuthenticationManager authenticationManager,
                          SecurityContextRepository contextRepository,
                          CsrfTokenRepository csrfRepository,
                          SessionAuthenticationStrategy sessionStrategy,
                          IdentityService identity,
                          AccountRepository accounts,
                          AccountAdminService accountAdmin) {
        this.authenticationManager = authenticationManager;
        this.contextRepository = contextRepository;
        this.csrfRepository = csrfRepository;
        this.sessionStrategy = sessionStrategy;
        this.identity = identity;
        this.accounts = accounts;
        this.accountAdmin = accountAdmin;
    }

    /** Obtain CSRF token before login; fetch a fresh one after login/logout. */
    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("token", token.getToken(), "headerName", token.getHeaderName());
    }

    @PostMapping("/login")
    public ResponseEntity<Void> login(@Valid @RequestBody LoginRequest request,
                                      HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        Authentication authenticated = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(request.username(), request.password()));
        sessionStrategy.onAuthentication(authenticated, httpRequest, httpResponse);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authenticated);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        csrfRepository.saveToken(null, httpRequest, httpResponse);
        var session = httpRequest.getSession(false);
        if (session != null) session.invalidate();
        SecurityContextHolder.clearContext();
        contextRepository.saveContext(SecurityContextHolder.createEmptyContext(), httpRequest, httpResponse);
        return ResponseEntity.noContent().build();
    }

    /** Self-service password change; the incremented credential version invalidates every session. */
    @PostMapping("/change-password")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody PasswordChangeRequest request) {
        accountAdmin.changeOwnPassword(request.currentPassword(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/me")
    public MeResponse me() {
        UUID accountId = identity.requireCurrentAccountId();
        Account account = accounts.findById(accountId).orElseThrow(() -> new ApiProblemException(
                HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "The request is not permitted."));
        AccountAccess access = identity.currentAccess().orElseThrow(() -> new ApiProblemException(
                HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "The request is not permitted."));
        return new MeResponse(accountId, account.getUsername(), account.getDisplayName(),
                access.roles(), access.repairScopes(), access.managedAreaIds());
    }

    public record LoginRequest(@NotBlank String username, @NotBlank String password) {}

    public record PasswordChangeRequest(@NotBlank String currentPassword, @NotBlank String newPassword) {}

    public record MeResponse(UUID id, String username, String displayName,
                             Set<Role> roles,
                             Set<AccountAccess.RepairScopeView> repairScopes,
                             Set<UUID> managedAreaIds) {}
}
