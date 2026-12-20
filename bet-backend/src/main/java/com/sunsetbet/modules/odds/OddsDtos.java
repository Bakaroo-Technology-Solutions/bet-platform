package com.sunsetbet.modules.odds;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class OddsDtos {
    private OddsDtos() {}
    public record PublicMarketOdds(long marketId, String marketKey, String marketType, String status,
            Instant updatedAt, List<PublicOutcomeOdds> outcomes) {}
    public record PublicOutcomeOdds(long outcomeId, String outcomeKey, String label, BigDecimal decimalOdds,
            long version, Instant updatedAt, Instant expiresAt) {}
    public record ManualOddsRequest(@NotNull @DecimalMin("1.00001") @Digits(integer=7,fraction=12) BigDecimal decimalOdds,
            @NotNull @PositiveOrZero Long expectedVersion, @NotBlank @Size(max=240) String reason,
            @NotNull java.util.UUID changeId) {}
    public record MarginRequest(@NotNull @DecimalMin("0.0") @DecimalMax("0.5") @Digits(integer=1,fraction=6) BigDecimal targetMargin,
            @Min(5) @Max(86400) int expirySeconds, @NotNull @PositiveOrZero Long expectedVersion) {}
    public record OddsSettingsView(long marketId,BigDecimal targetMargin,int expirySeconds,long version) {}
    public record AcceptedOdds(BigDecimal decimalOdds,long version) {}
    public record ProviderOddsMessage(@NotBlank @Size(max=80) String providerKey,
            @NotBlank @Size(max=160) String messageId, @NotNull @Positive BigDecimal decimalOdds,
            @NotNull Instant providerTimestamp) {}
    public record ProviderMarketOddsRequest(long marketId, String providerKey, String messageId,
            Instant providerTimestamp, java.util.Map<String, BigDecimal> outcomes) {}
    public record OddsChangedMessage(long eventId, long marketId, String marketKey, String marketType,
            String marketStatus, long outcomeId, String outcomeKey, String label, BigDecimal decimalOdds,
            long version, Instant updatedAt, Instant expiresAt) {}
}
