package com.sunsetbet.modules.identity;

import java.util.Base64;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;

@Configuration
public class AuthSecurityConfiguration {
    @Bean
    AuthenticationEntryPoint authenticationEntryPoint(AuthAuditService audit, ObjectMapper mapper) {
        return (request, response, exception) -> {
            recordFailure(audit, request, "AUTHENTICATION_DENIED", "DENIED");
            writeProblem(mapper, response, HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized", "Authentication is required.");
        };
    }

    @Bean
    AccessDeniedHandler accessDeniedHandler(AuthAuditService audit, ObjectMapper mapper) {
        return (request, response, exception) -> {
            recordFailure(audit, request, "AUTHORIZATION_DENIED", "DENIED");
            writeProblem(mapper, response, HttpServletResponse.SC_FORBIDDEN, "Forbidden", "You do not have permission to perform this action.");
        };
    }

    private static void recordFailure(AuthAuditService audit, jakarta.servlet.http.HttpServletRequest request, String action, String outcome) {
        try {
            var authentication = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
            Long userId = authentication instanceof org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken jwt
                    ? Long.valueOf(jwt.getToken().getSubject()) : null;
            String session = authentication instanceof org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken jwt
                    ? jwt.getToken().getClaimAsString("sid") : null;
            Object correlation = request.getAttribute(com.sunsetbet.platform.api.RequestCorrelationFilter.REQUEST_ATTRIBUTE);
            audit.record(userId, null, action, outcome, session, correlation instanceof String id ? id : null, request.getRemoteAddr());
        } catch (RuntimeException ignored) {
            // Authentication failures must still return a safe response if audit storage is unavailable.
        }
    }

    private static void writeProblem(ObjectMapper mapper, HttpServletResponse response, int status, String title, String detail) throws java.io.IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        mapper.writeValue(response.getOutputStream(), Map.of("type", "about:blank", "title", title, "status", status, "detail", detail));
    }

    @Bean
    JwtDecoder jwtDecoder(@Value("${app.security.jwt-secret-base64:}") String secret, JdbcTemplate jdbc) {
        var key = new SecretKeySpec(AuthTokenService.decodeSecret(secret, "AUTH_JWT_SECRET_BASE64"), "HmacSHA256");
        var decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(org.springframework.security.oauth2.jose.jws.MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> liveSessionValidator = jwt -> {
            String sessionId = jwt.getClaimAsString("sid");
            if (sessionId == null) return OAuth2TokenValidatorResult.failure(new org.springframework.security.oauth2.core.OAuth2Error("invalid_token", "Session is missing", null));
            long userId;
            try { userId = Long.parseLong(jwt.getSubject()); }
            catch (RuntimeException exception) { return OAuth2TokenValidatorResult.failure(new org.springframework.security.oauth2.core.OAuth2Error("invalid_token", "Invalid subject", null)); }
            Integer active = jdbc.queryForObject("SELECT COUNT(*) FROM auth_sessions s JOIN users u ON u.id=s.user_id WHERE s.id=? AND s.user_id=? AND s.revoked_at_utc IS NULL AND s.expires_at_utc>UTC_TIMESTAMP(6) AND u.status='ACTIVE' AND u.suspended_at_utc IS NULL AND (u.locked_until_utc IS NULL OR u.locked_until_utc<=UTC_TIMESTAMP(6))", Integer.class, sessionId, userId);
            return active != null && active == 1 ? OAuth2TokenValidatorResult.success() : OAuth2TokenValidatorResult.failure(new org.springframework.security.oauth2.core.OAuth2Error("invalid_token", "Session is revoked or inactive", null));
        };
        decoder.setJwtValidator(new org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator<>(org.springframework.security.oauth2.jwt.JwtValidators.createDefaultWithIssuer("sunset-bet"), liveSessionValidator));
        return decoder;
    }

    @Bean
    Converter<Jwt, ? extends AbstractAuthenticationToken> jwtAuthenticationConverter() {
        return jwt -> {
            List<String> permissions = jwt.getClaimAsStringList("authorities");
            List<SimpleGrantedAuthority> authorities = (permissions == null ? List.<String>of() : permissions).stream().map(SimpleGrantedAuthority::new).toList();
            return new JwtAuthenticationToken(jwt, authorities, jwt.getSubject());
        };
    }
}
