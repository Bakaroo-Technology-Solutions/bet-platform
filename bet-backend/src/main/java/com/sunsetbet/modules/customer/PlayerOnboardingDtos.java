package com.sunsetbet.modules.customer;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.AssertTrue;

public final class PlayerOnboardingDtos {
    private PlayerOnboardingDtos() { }
    public record RegistrationRequest(@NotBlank @Size(max=100) String firstName,
            @NotBlank @Size(max=100) String lastName, @NotBlank @Pattern(regexp="\\+[1-9][0-9]{7,14}") String phoneNumber,
            @Email @Size(max=254) String email, @NotNull LocalDate dateOfBirth,
            @NotBlank @Size(min=12,max=128) String password, @Pattern(regexp="[A-Z]{2}") String countryCode,
            @NotBlank @Size(max=1000) String address, @NotBlank @Size(max=12) String preferredLanguage,
            @NotBlank @Size(max=40) String termsVersion, @NotBlank @Size(max=40) String privacyVersion,
            @AssertTrue boolean termsAccepted, @AssertTrue boolean privacyAccepted) { }
    public record RegistrationResponse(long playerId, String status, String identityStatus, String message) { }
    public record EligibilityResponse(boolean eligibleToBet, boolean eligibleForRealMoney, String playerStatus,
            String identityStatus, List<String> reasons, String policyVersion, Instant assessedAt) { }
    public record VerificationCase(long caseId, long playerId, String firstName, String lastName, String maskedPhone, String maskedEmail, String countryCode, String preferredLanguage,
            String playerStatus, String identityStatus, boolean ageEligible, Instant createdAt) { }
    public record VerificationDecisionRequest(@NotBlank @Pattern(regexp="VERIFIED|REJECTED") String decision,
            @NotBlank @Size(max=64) String reasonCode, @Size(max=500) String note) { }
}
