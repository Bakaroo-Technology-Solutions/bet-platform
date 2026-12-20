package com.sunsetbet.modules.identity;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthenticationController {
    private final AuthenticationService authentication;
    public AuthenticationController(AuthenticationService authentication) { this.authentication = authentication; }

    @PostMapping("/login")
    TokenResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return authentication.login(request, http.getRemoteAddr(), http.getHeader("User-Agent"), correlation(http));
    }
    @PostMapping("/refresh")
    TokenResponse refresh(@Valid @RequestBody RefreshRequest request, HttpServletRequest http) {
        return authentication.refresh(request.refreshToken(), request.deviceName(), http.getHeader("User-Agent"), http.getRemoteAddr(), correlation(http));
    }
    @PostMapping("/logout")
    Map<String,String> logout(JwtAuthenticationToken principal, HttpServletRequest http) {
        authentication.logout(userId(principal), sessionId(principal), correlation(http), http.getRemoteAddr());
        return Map.of("status", "logged_out");
    }
    @PostMapping("/logout-all")
    Map<String,String> logoutAll(JwtAuthenticationToken principal, HttpServletRequest http) {
        authentication.logoutAll(userId(principal), correlation(http), http.getRemoteAddr());
        return Map.of("status", "sessions_revoked");
    }
    @GetMapping("/sessions")
    java.util.List<SessionView> sessions(JwtAuthenticationToken principal) {
        return authentication.sessions(userId(principal), sessionId(principal));
    }
    @DeleteMapping("/sessions/{sessionId}")
    Map<String,String> revoke(@PathVariable String sessionId, JwtAuthenticationToken principal, HttpServletRequest http) {
        authentication.revokeSession(userId(principal), sessionId, correlation(http), http.getRemoteAddr());
        return Map.of("status", "session_revoked");
    }
    @PostMapping("/password-reset")
    org.springframework.http.ResponseEntity<Map<String,String>> requestReset(@Valid @RequestBody PasswordResetRequest request, HttpServletRequest http) {
        authentication.requestPasswordReset(request.usernameOrEmail(), http.getRemoteAddr(), correlation(http));
        return org.springframework.http.ResponseEntity.accepted().body(Map.of("message", "If the account can be verified, password reset instructions will be sent."));
    }
    @PostMapping("/password-reset/confirm")
    Map<String,String> confirmReset(@Valid @RequestBody PasswordResetConfirmRequest request, HttpServletRequest http) {
        authentication.resetPassword(request.token(), request.newPassword(), correlation(http), http.getRemoteAddr());
        return Map.of("status", "password_updated");
    }
    @PostMapping("/mfa/enroll")
    MfaEnrollmentResponse enroll(@Valid @RequestBody MfaEnrollmentRequest request, HttpServletRequest http) {
        return authentication.enrollMfa(request, correlation(http), http.getRemoteAddr());
    }
    @PostMapping("/mfa/confirm")
    Map<String,String> confirmMfa(@Valid @RequestBody MfaConfirmRequest request, HttpServletRequest http) {
        authentication.confirmMfa(request, correlation(http), http.getRemoteAddr());
        return Map.of("status", "mfa_enabled");
    }
    private static long userId(JwtAuthenticationToken token) {
        try { return Long.parseLong(token.getToken().getSubject()); }
        catch (RuntimeException exception) { throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid session"); }
    }
    private static String sessionId(JwtAuthenticationToken token) { return token.getToken().getClaimAsString("sid"); }
    private static String correlation(HttpServletRequest request) {
        Object value = request.getAttribute(com.sunsetbet.platform.api.RequestCorrelationFilter.REQUEST_ATTRIBUTE);
        return value instanceof String id ? id : null;
    }
}
