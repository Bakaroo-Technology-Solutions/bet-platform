package com.sunsetbet.modules.betslip;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** One canonical payout calculation: decimal odds product, then one ETB minor-unit rounding. */
public final class BetSlipCalculation {
    public static final int MONEY_SCALE = 2;
    private BetSlipCalculation() {}

    public static Quote quote(BigDecimal stake, List<BigDecimal> odds) {
        if (stake == null || odds == null || odds.isEmpty()) throw new IllegalArgumentException("Stake and at least one selection are required");
        if (stake.signum() <= 0 || stake.scale() > MONEY_SCALE) throw new IllegalArgumentException("Stake must be positive and use at most two decimal places");
        BigDecimal combined = BigDecimal.ONE;
        for (BigDecimal price : odds) {
            if (price == null || price.compareTo(BigDecimal.ONE) <= 0) throw new IllegalArgumentException("Every selection must have decimal odds greater than 1");
            combined = combined.multiply(price);
        }
        BigDecimal gross = stake.multiply(combined).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
        BigDecimal net = gross.subtract(stake).setScale(MONEY_SCALE, RoundingMode.UNNECESSARY);
        return new Quote(combined, gross, net);
    }

    public record Quote(BigDecimal combinedOdds, BigDecimal potentialGrossReturns, BigDecimal potentialNetWinnings) {}
}
