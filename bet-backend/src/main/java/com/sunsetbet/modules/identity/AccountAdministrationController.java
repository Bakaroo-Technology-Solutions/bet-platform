package com.sunsetbet.modules.identity;

import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

record RoleAssignmentRequest(@NotBlank String roleKey, @NotBlank @jakarta.validation.constraints.Size(max = 100) String idempotencyKey) { }
record AdminChangeSubmission(@NotBlank @jakarta.validation.constraints.Size(max = 100) String idempotencyKey) { }

@RestController
@RequestMapping("/api/v1/admin/users")
public class AccountAdministrationController {
    private final AccountAdministrationService accounts;
    public AccountAdministrationController(AccountAdministrationService accounts) { this.accounts=accounts; }

    @PostMapping("/{userId}/suspend")
    @PreAuthorize("hasAuthority('PERM_AUTH_USERS_MANAGE')")
    Map<String,String> suspend(@PathVariable long userId, @Valid @RequestBody AdminChangeSubmission body, JwtAuthenticationToken actor, HttpServletRequest request) {
        String id = accounts.requestChange(actorId(actor), userId, "SUSPEND", null, body.idempotencyKey(), correlation(request), request.getRemoteAddr());
        return Map.of("status", "pending_approval", "changeRequestId", id);
    }
    @PostMapping("/{userId}/reinstate")
    @PreAuthorize("hasAuthority('PERM_AUTH_USERS_MANAGE')")
    Map<String,String> reinstate(@PathVariable long userId, @Valid @RequestBody AdminChangeSubmission body, JwtAuthenticationToken actor, HttpServletRequest request) {
        String id = accounts.requestChange(actorId(actor), userId, "REINSTATE", null, body.idempotencyKey(), correlation(request), request.getRemoteAddr());
        return Map.of("status", "pending_approval", "changeRequestId", id);
    }
    @PostMapping("/{userId}/roles")
    @PreAuthorize("hasAuthority('PERM_AUTH_ROLES_ASSIGN')")
    Map<String,String> assignRole(@PathVariable long userId, @Valid @RequestBody RoleAssignmentRequest body, JwtAuthenticationToken actor, HttpServletRequest request) {
        String id = accounts.requestChange(actorId(actor), userId, "GRANT_ROLE", body.roleKey(), body.idempotencyKey(), correlation(request), request.getRemoteAddr());
        return Map.of("status", "pending_approval", "changeRequestId", id);
    }
    private static long actorId(JwtAuthenticationToken token) { return Long.parseLong(token.getToken().getSubject()); }
    private static String correlation(HttpServletRequest request) {
        Object value = request.getAttribute(com.sunsetbet.platform.api.RequestCorrelationFilter.REQUEST_ATTRIBUTE);
        return value instanceof String id ? id : null;
    }
}
