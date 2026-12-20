package com.sunsetbet.modules.identity;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class AccountAdministrationService {
    private final JdbcTemplate jdbc;
    private final AuthAuditService audit;
    private final SensitiveActionPolicy actionPolicy;
    public AccountAdministrationService(JdbcTemplate jdbc, AuthAuditService audit, SensitiveActionPolicy actionPolicy) { this.jdbc=jdbc; this.audit=audit; this.actionPolicy=actionPolicy; }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public String requestChange(long makerId, long targetId, String action, String roleKey, String idempotencyKey,
                                String correlationId, String address) {
        requireIndependentAdmin(makerId, targetId, "ADMIN_CHANGE_REQUEST", correlationId, address);
        String permission = "GRANT_ROLE".equals(action) ? "AUTH_ROLES_ASSIGN" : "AUTH_USERS_MANAGE";
        requirePermission(makerId, permission, correlationId, address);
        if (!List.of("SUSPEND", "REINSTATE", "GRANT_ROLE").contains(action)
                || ("GRANT_ROLE".equals(action) != (roleKey != null && !roleKey.isBlank()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid administrative change request");
        }
        Boolean targetExists = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM users WHERE id=?)", Boolean.class, targetId);
        if (!Boolean.TRUE.equals(targetExists)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Target account not found");
        String normalizedRole = roleKey == null ? null : roleKey.trim().toUpperCase(java.util.Locale.ROOT);
        if ("SUPER_ADMIN".equals(normalizedRole)) throw denied(makerId, "ROLE_ASSIGN", correlationId, address, "Super administrators are provisioned out of band");
        String requestHash = AuthAuditService.hash(targetId + ":" + action + ":" + (normalizedRole == null ? "" : normalizedRole));
        if ("GRANT_ROLE".equals(action)) {
            Integer roleCount = jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE role_key=?", Integer.class, normalizedRole);
            if (roleCount == null || roleCount != 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown role");
        }
        String id = java.util.UUID.randomUUID().toString();
        jdbc.update("INSERT INTO administrative_change_requests(id,maker_user_id,target_user_id,action_key,role_key,idempotency_key,request_hash,status,created_at_utc) VALUES (?,?,?,?,?,?,?,'PENDING',UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE id=id",
                id, makerId, targetId, action, normalizedRole, idempotencyKey, requestHash);
        var existing = jdbc.queryForMap("SELECT id,request_hash FROM administrative_change_requests WHERE maker_user_id=? AND idempotency_key=? FOR UPDATE", makerId, idempotencyKey);
        String actualId = (String)existing.get("id");
        if (!requestHash.equals(existing.get("request_hash"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency key was used for a different administrative change");
        if (!id.equals(actualId)) return actualId;
        audit.record(makerId, null, "ADMIN_CHANGE_REQUEST", "PENDING", null, correlationId, address);
        return actualId;
    }

    @Transactional(readOnly = true)
    public java.util.List<AdministrativeChangeView> pendingChanges(long reviewerId) {
        Boolean canManageUsers = hasPermission(reviewerId, "AUTH_USERS_MANAGE");
        Boolean canAssignRoles = hasPermission(reviewerId, "AUTH_ROLES_ASSIGN");
        if (!Boolean.TRUE.equals(canManageUsers) && !Boolean.TRUE.equals(canAssignRoles)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The operator lacks approval permissions");
        return jdbc.query("SELECT id,maker_user_id,target_user_id,action_key,role_key,created_at_utc FROM administrative_change_requests WHERE status='PENDING' AND ((action_key='GRANT_ROLE' AND ?=TRUE) OR (action_key<>'GRANT_ROLE' AND ?=TRUE)) ORDER BY created_at_utc LIMIT 200",
                (rs, row) -> new AdministrativeChangeView(rs.getString("id"), rs.getLong("maker_user_id"), rs.getLong("target_user_id"), rs.getString("action_key"), rs.getString("role_key"), rs.getTimestamp("created_at_utc").toInstant()), Boolean.TRUE.equals(canAssignRoles), Boolean.TRUE.equals(canManageUsers));
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void approveChange(long reviewerId, String requestId, String correlationId, String address) {
        var rows = jdbc.queryForList("SELECT maker_user_id,target_user_id,action_key,role_key,status FROM administrative_change_requests WHERE id=? FOR UPDATE", requestId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Administrative change request not found");
        var row = rows.getFirst();
        long makerId = ((Number)row.get("maker_user_id")).longValue();
        long targetId = ((Number)row.get("target_user_id")).longValue();
        String action = (String)row.get("action_key");
        if (!"PENDING".equals(row.get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Administrative change request is no longer pending");
        if (reviewerId == makerId) throw denied(reviewerId, "ADMIN_CHANGE_APPROVE", correlationId, address, "The requester cannot approve their own administrative change");
        requireIndependentAdmin(reviewerId, targetId, "ADMIN_CHANGE_APPROVE", correlationId, address);
        requirePermission(reviewerId, "GRANT_ROLE".equals(action) ? "AUTH_ROLES_ASSIGN" : "AUTH_USERS_MANAGE", correlationId, address);

        if ("SUSPEND".equals(action)) suspend(reviewerId, targetId, correlationId, address);
        else if ("REINSTATE".equals(action)) reinstate(reviewerId, targetId, correlationId, address);
        else assignRole(reviewerId, targetId, (String)row.get("role_key"), correlationId, address);

        jdbc.update("UPDATE administrative_change_requests SET status='APPROVED',reviewer_user_id=?,reviewed_at_utc=UTC_TIMESTAMP(6),version=version+1 WHERE id=? AND status='PENDING'", reviewerId, requestId);
        audit.record(reviewerId, null, "ADMIN_CHANGE_APPROVE", "SUCCESS", null, correlationId, address);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    public void rejectChange(long reviewerId, String requestId, String correlationId, String address) {
        var rows = jdbc.queryForList("SELECT maker_user_id,target_user_id,action_key,status FROM administrative_change_requests WHERE id=? FOR UPDATE", requestId);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Administrative change request not found");
        var row = rows.getFirst();
        long makerId = ((Number)row.get("maker_user_id")).longValue();
        long targetId = ((Number)row.get("target_user_id")).longValue();
        if (!"PENDING".equals(row.get("status"))) throw new ResponseStatusException(HttpStatus.CONFLICT, "Administrative change request is no longer pending");
        if (reviewerId == makerId) throw denied(reviewerId, "ADMIN_CHANGE_REJECT", correlationId, address, "The requester cannot reject their own administrative change");
        requireIndependentAdmin(reviewerId, targetId, "ADMIN_CHANGE_REJECT", correlationId, address);
        requirePermission(reviewerId, "GRANT_ROLE".equals(row.get("action_key")) ? "AUTH_ROLES_ASSIGN" : "AUTH_USERS_MANAGE", correlationId, address);
        jdbc.update("UPDATE administrative_change_requests SET status='REJECTED',reviewer_user_id=?,reviewed_at_utc=UTC_TIMESTAMP(6),version=version+1 WHERE id=? AND status='PENDING'", reviewerId, requestId);
        audit.record(reviewerId, null, "ADMIN_CHANGE_REJECT", "SUCCESS", null, correlationId, address);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    void suspend(long actorId, long targetId, String correlationId, String address) {
        requireIndependentAdmin(actorId, targetId, "ACCOUNT_SUSPEND", correlationId, address);
        requireTargetAdminGuard(actorId, targetId);
        int count = jdbc.update("UPDATE users SET suspended_at_utc=UTC_TIMESTAMP(6),version=version+1 WHERE id=? AND status='ACTIVE' AND suspended_at_utc IS NULL", targetId);
        if (count == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found or already suspended");
        revokeAll(targetId, "ACCOUNT_SUSPENDED");
        audit.record(actorId, null, "ACCOUNT_SUSPEND", "SUCCESS", null, correlationId, address);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    void reinstate(long actorId, long targetId, String correlationId, String address) {
        requireIndependentAdmin(actorId, targetId, "ACCOUNT_REINSTATE", correlationId, address);
        requireTargetAdminGuard(actorId, targetId);
        int count = jdbc.update("UPDATE users SET suspended_at_utc=NULL,failed_login_count=0,locked_until_utc=NULL,version=version+1 WHERE id=? AND suspended_at_utc IS NOT NULL", targetId);
        if (count == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Suspended account not found");
        audit.record(actorId, null, "ACCOUNT_REINSTATE", "SUCCESS", null, correlationId, address);
    }

    @Transactional(noRollbackFor = ResponseStatusException.class)
    void assignRole(long actorId, long targetId, String roleKey, String correlationId, String address) {
        requireIndependentAdmin(actorId, targetId, "ROLE_ASSIGN", correlationId, address);
        if ("SUPER_ADMIN".equals(roleKey)) throw denied(actorId, "ROLE_ASSIGN", correlationId, address, "Super administrators are provisioned out of band");
        Boolean actorIsSuper = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key='SUPER_ADMIN')", Boolean.class, actorId);
        Integer known = jdbc.queryForObject("SELECT COUNT(*) FROM roles WHERE role_key=?", Integer.class, roleKey);
        if (known == null || known != 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown role");
        Boolean targetExists = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM users WHERE id=? AND status='ACTIVE' AND suspended_at_utc IS NULL)", Boolean.class, targetId);
        if (!Boolean.TRUE.equals(targetExists)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Active account not found");
        jdbc.queryForObject("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, targetId);
        Boolean targetIsSuper = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key='SUPER_ADMIN')", Boolean.class, targetId);
        if (Boolean.TRUE.equals(targetIsSuper)) throw denied(actorId, "ROLE_ASSIGN", correlationId, address, "Super administrator accounts are managed out of band");
        Boolean roleHasAssignmentPower = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM role_permissions rp JOIN permissions p ON p.id=rp.permission_id JOIN roles r ON r.id=rp.role_id WHERE r.role_key=? AND p.permission_key='AUTH_ROLES_ASSIGN')", Boolean.class, roleKey);
        if (Boolean.TRUE.equals(roleHasAssignmentPower) && !Boolean.TRUE.equals(actorIsSuper)) throw denied(actorId, "ROLE_ASSIGN", correlationId, address, "Only a super administrator can grant administrative roles");
        Boolean exceedsActor = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM roles target_role JOIN role_permissions target_permission ON target_permission.role_id=target_role.id WHERE target_role.role_key=? AND NOT EXISTS(SELECT 1 FROM user_roles actor_role JOIN role_permissions actor_permission ON actor_permission.role_id=actor_role.role_id WHERE actor_role.user_id=? AND actor_permission.permission_id=target_permission.permission_id))", Boolean.class, roleKey, actorId);
        if (Boolean.TRUE.equals(exceedsActor) && !Boolean.TRUE.equals(actorIsSuper)) throw denied(actorId, "ROLE_ASSIGN", correlationId, address, "Role would grant permissions the operator does not hold");
        Boolean staffRole = jdbc.queryForObject("SELECT ? <> 'PLAYER'", Boolean.class, roleKey);
        Boolean targetMfa = jdbc.queryForObject("SELECT mfa_enabled FROM users WHERE id=?", Boolean.class, targetId);
        if (Boolean.TRUE.equals(staffRole) && !Boolean.TRUE.equals(targetMfa)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Staff accounts must enroll MFA before role assignment");
        if ("FINANCE_MAKER".equals(roleKey) || "FINANCE_CHECKER".equals(roleKey)) {
            String other = "FINANCE_MAKER".equals(roleKey) ? "FINANCE_CHECKER" : "FINANCE_MAKER";
            Boolean conflict = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key=?)", Boolean.class, targetId, other);
            if (Boolean.TRUE.equals(conflict)) throw denied(actorId, "ROLE_ASSIGN", correlationId, address, "Finance maker and checker roles are mutually exclusive");
        }
        jdbc.update("INSERT IGNORE INTO user_roles(user_id,role_id,granted_at_utc) SELECT ?,id,UTC_TIMESTAMP(6) FROM roles WHERE role_key=?", targetId, roleKey);
        revokeAll(targetId, "ROLE_CHANGED");
        audit.record(actorId, null, "ROLE_ASSIGN", "SUCCESS", null, correlationId, address);
    }

    private void revokeAll(long targetId, String reason) {
        jdbc.update("UPDATE auth_sessions SET revoked_at_utc=COALESCE(revoked_at_utc,UTC_TIMESTAMP(6)),revoke_reason=? WHERE user_id=? AND revoked_at_utc IS NULL", reason, targetId);
        jdbc.update("UPDATE auth_refresh_tokens t JOIN auth_sessions s ON s.id=t.session_id SET t.revoked_at_utc=COALESCE(t.revoked_at_utc,UTC_TIMESTAMP(6)) WHERE s.user_id=?", targetId);
    }

    private void requireIndependentAdmin(long actorId, long targetId, String action, String correlationId, String address) {
        try { actionPolicy.requireIndependentAdministration(actorId, targetId); }
        catch (ResponseStatusException exception) { throw denied(actorId, action, correlationId, address, exception.getReason()); }
    }

    private void requireTargetAdminGuard(long actorId, long targetId) {
        Boolean targetSuper = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key='SUPER_ADMIN')", Boolean.class, targetId);
        if (Boolean.TRUE.equals(targetSuper)) throw denied(actorId, "ACCOUNT_MANAGE", null, null, "Super administrator accounts are managed out of band");
        Boolean targetAdministrator = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN role_permissions rp ON rp.role_id=ur.role_id JOIN permissions p ON p.id=rp.permission_id WHERE ur.user_id=? AND p.permission_key='AUTH_USERS_MANAGE')", Boolean.class, targetId);
        Boolean actorSuper = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN roles r ON r.id=ur.role_id WHERE ur.user_id=? AND r.role_key='SUPER_ADMIN')", Boolean.class, actorId);
        if (Boolean.TRUE.equals(targetAdministrator) && !Boolean.TRUE.equals(actorSuper)) throw denied(actorId, "ACCOUNT_MANAGE", null, null, "Only a super administrator can manage administrative accounts");
    }

    private void requirePermission(long userId, String permission, String correlationId, String address) {
        Boolean allowed = jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN role_permissions rp ON rp.role_id=ur.role_id JOIN permissions p ON p.id=rp.permission_id WHERE ur.user_id=? AND p.permission_key=?)", Boolean.class, userId, permission);
        if (!Boolean.TRUE.equals(allowed)) throw denied(userId, "ADMIN_CHANGE", correlationId, address, "The operator lacks the required permission");
    }

    private Boolean hasPermission(long userId, String permission) {
        return jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM user_roles ur JOIN role_permissions rp ON rp.role_id=ur.role_id JOIN permissions p ON p.id=rp.permission_id WHERE ur.user_id=? AND p.permission_key=?)", Boolean.class, userId, permission);
    }

    private ResponseStatusException denied(long actorId, String action, String correlationId, String address, String reason) {
        audit.record(actorId, null, action, "DENIED", null, correlationId, address);
        return new ResponseStatusException(HttpStatus.FORBIDDEN, reason);
    }
}
