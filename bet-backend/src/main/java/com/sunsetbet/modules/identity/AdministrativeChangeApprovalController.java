package com.sunsetbet.modules.identity;

import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/api/v1/admin/change-requests")
public class AdministrativeChangeApprovalController {
    private final AccountAdministrationService changes;
    public AdministrativeChangeApprovalController(AccountAdministrationService changes) { this.changes = changes; }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('PERM_AUTH_USERS_MANAGE','PERM_AUTH_ROLES_ASSIGN')")
    java.util.List<AdministrativeChangeView> pending(JwtAuthenticationToken actor) {
        return changes.pendingChanges(actorId(actor));
    }

    @PostMapping("/{requestId}/approve")
    @PreAuthorize("hasAnyAuthority('PERM_AUTH_USERS_MANAGE','PERM_AUTH_ROLES_ASSIGN')")
    Map<String,String> approve(@PathVariable String requestId, JwtAuthenticationToken actor, HttpServletRequest request) {
        changes.approveChange(actorId(actor), requestId, correlation(request), request.getRemoteAddr());
        return Map.of("status", "approved");
    }

    @PostMapping("/{requestId}/reject")
    @PreAuthorize("hasAnyAuthority('PERM_AUTH_USERS_MANAGE','PERM_AUTH_ROLES_ASSIGN')")
    Map<String,String> reject(@PathVariable String requestId, JwtAuthenticationToken actor, HttpServletRequest request) {
        changes.rejectChange(actorId(actor), requestId, correlation(request), request.getRemoteAddr());
        return Map.of("status", "rejected");
    }

    private static long actorId(JwtAuthenticationToken token) { return Long.parseLong(token.getToken().getSubject()); }
    private static String correlation(HttpServletRequest request) {
        Object value = request.getAttribute(com.sunsetbet.platform.api.RequestCorrelationFilter.REQUEST_ATTRIBUTE);
        return value instanceof String id ? id : null;
    }
}
