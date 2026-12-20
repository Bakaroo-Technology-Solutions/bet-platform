package com.sunsetbet.modules.odds;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** Decimal odds policy: five places, HALF_UP; margin is added proportionally to implied probabilities. */
public final class OddsCalculation {
    public static final int SCALE = 5;
    public static final RoundingMode ROUNDING = RoundingMode.HALF_UP;
    public static final BigDecimal MIN_ODDS = new BigDecimal("1.00001");
    public static final BigDecimal MAX_ODDS = new BigDecimal("1000.00000");

    private OddsCalculation() {}

    public static BigDecimal canonical(BigDecimal value) {
        if (value == null || value.compareTo(MIN_ODDS) < 0 || value.compareTo(MAX_ODDS) > 0)
            throw new IllegalArgumentException("Decimal odds must be between 1.00001 and 1000.00000");
        // Incoming precision is rounded at the domain boundary; callers never use binary floating point.
        return value.setScale(SCALE, ROUNDING);
    }

    /** Normalizes a complete outcome set so its implied probability sums to 1 + target margin. */
    public static List<BigDecimal> applyMargin(List<BigDecimal> rawOdds, BigDecimal targetMargin) {
        if (rawOdds == null || rawOdds.size() < 2) throw new IllegalArgumentException("At least two outcomes are required");
        if (targetMargin == null || targetMargin.signum() < 0 || targetMargin.compareTo(new BigDecimal("0.5")) > 0)
            throw new IllegalArgumentException("Target margin must be between 0 and 0.5");
        List<BigDecimal> raw = rawOdds.stream().map(OddsCalculation::canonical).toList();
        BigDecimal impliedSum = raw.stream().map(o -> BigDecimal.ONE.divide(o, 16, ROUNDING)).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal target = BigDecimal.ONE.add(targetMargin);
        return raw.stream().map(o -> {
            BigDecimal p = BigDecimal.ONE.divide(o, 16, ROUNDING).multiply(target).divide(impliedSum, 16, ROUNDING);
            return BigDecimal.ONE.divide(p, SCALE, ROUNDING);
        }).toList();
    }
}
