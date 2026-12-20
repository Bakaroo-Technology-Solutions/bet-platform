package com.sunsetbet.modules.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

record LoginRequest(@NotBlank @Size(max = 254) String username, @NotBlank @Size(max = 128) String password,
                    @Size(min = 6, max = 6) String totpCode, @Size(max = 120) String deviceName) { }
record RefreshRequest(@NotBlank @Size(max = 100) String refreshToken, @Size(max = 120) String deviceName) { }
record PasswordResetRequest(@NotBlank @Size(max = 254) String usernameOrEmail) { }
record PasswordResetConfirmRequest(@NotBlank String token, @NotBlank @Size(min = 12, max = 128) String newPassword) { }
record MfaEnrollmentRequest(@NotBlank @Size(max = 254) String username, @NotBlank @Size(max = 128) String password) { }
record MfaConfirmRequest(@NotBlank @Size(max = 254) String username, @NotBlank @Size(max = 128) String password,
                         @NotBlank @Size(min = 6, max = 6) String code) { }
record TokenResponse(String tokenType, String accessToken, String refreshToken, long expiresInSeconds, String sessionId) { }
record MfaEnrollmentResponse(String secret, String provisioningUri) { }
record SessionView(String sessionId, String deviceName, String userAgent, String remoteAddress,
                   boolean current, String status, java.time.Instant createdAt, java.time.Instant lastSeenAt,
                   java.time.Instant expiresAt, java.time.Instant revokedAt) { }
record AdministrativeChangeView(String requestId, long makerUserId, long targetUserId, String action,
                                String roleKey, java.time.Instant createdAt) { }
