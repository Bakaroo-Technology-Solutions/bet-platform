package com.sunsetbet.modules.betslip;

import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class BetSlipDtos {
    private BetSlipDtos() {}
    public record AddSelectionRequest(@Positive long outcomeId) {}
    public record SubmitBetRequest(@NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal stake,
            boolean confirmChangedOdds, @NotEmpty List<@Valid AcceptedOddsVersion> acceptedOdds,
            @NotBlank @Size(max=100) String idempotencyKey) {}
    public record AcceptedOddsVersion(@Positive long outcomeId,@PositiveOrZero long version) {}
    public record SelectionView(long outcomeId, String event, String market, String outcome,
            BigDecimal quotedOdds, BigDecimal currentOdds, long oddsVersion, Instant oddsExpireAt) {}
    public record BetSlipView(long slipId, String status, String betType, String currency,
            List<SelectionView> selections, BigDecimal stake, BigDecimal combinedOdds,
            BigDecimal potentialGrossReturns, BigDecimal potentialNetWinnings, boolean guaranteedReturns) {}
    public record BetAcceptedView(long placementId, String receiptId, String status, String betType, String currency,
            BigDecimal stake, BigDecimal acceptedCombinedOdds, BigDecimal potentialGrossReturns,
            BigDecimal potentialNetWinnings, boolean guaranteedReturns, List<AcceptedSelectionView> selections, Instant placedAt) {}
    public record AcceptedSelectionView(long outcomeId,String marketKey,String outcomeKey,BigDecimal acceptedOdds,long oddsVersion){}
    public record BettingControlsView(BigDecimal minimumStake,BigDecimal maximumStake,int maximumSelections,
            BigDecimal maximumPotentialReturn,boolean restrictSameEventAccumulators,boolean enabled,long version) {}
    public record BettingControlsRequest(@NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal minimumStake,
            @NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal maximumStake,
            @Min(1) @Max(50) int maximumSelections,
            @NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal maximumPotentialReturn,
            boolean restrictSameEventAccumulators,boolean enabled,@NotNull @PositiveOrZero Long expectedVersion) {}
    public record RiskControlsView(BigDecimal maximumPlayerLiability,BigDecimal maximumEventLiability,
            BigDecimal maximumMarketLiability,BigDecimal maximumOperatorLiability,boolean enabled,long version){}
    public record RiskControlsRequest(@NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal maximumPlayerLiability,
            @NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal maximumEventLiability,
            @NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal maximumMarketLiability,
            @NotNull @DecimalMin("0.01") @Digits(integer=15,fraction=2) BigDecimal maximumOperatorLiability,
            boolean enabled,@NotNull @PositiveOrZero Long expectedVersion){}
}
