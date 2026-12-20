package com.sunsetbet.modules.betslip;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class BetSlipCalculationTest {
    @Test void singleUsesEtbHalfUpRoundingAndSeparatesGrossFromNet() {
        var quote=BetSlipCalculation.quote(new BigDecimal("10.00"),List.of(new BigDecimal("2.12500")));
        assertEquals(new BigDecimal("21.25"),quote.potentialGrossReturns());
        assertEquals(new BigDecimal("11.25"),quote.potentialNetWinnings());
    }
    @Test void accumulatorMultipliesDecimalOddsThenRoundsOnce() {
        var quote=BetSlipCalculation.quote(new BigDecimal("3.00"),List.of(new BigDecimal("1.90000"),new BigDecimal("2.10000")));
        assertEquals(new BigDecimal("3.9900000000"),quote.combinedOdds());
        assertEquals(new BigDecimal("11.97"),quote.potentialGrossReturns());
        assertEquals(new BigDecimal("8.97"),quote.potentialNetWinnings());
    }
    @Test void roundingHalfUpAtMinorUnitBoundary() {
        assertEquals(new BigDecimal("1.01"),BetSlipCalculation.quote(new BigDecimal("1.00"),List.of(new BigDecimal("1.00500"))).potentialGrossReturns());
    }
    @Test void rejectsMissingStakeSelectionsAndInvalidOdds() {
        assertThrows(IllegalArgumentException.class,()->BetSlipCalculation.quote(null,List.of(BigDecimal.valueOf(2))));
        assertThrows(IllegalArgumentException.class,()->BetSlipCalculation.quote(BigDecimal.ONE,List.of()));
        assertThrows(IllegalArgumentException.class,()->BetSlipCalculation.quote(BigDecimal.ONE,List.of(BigDecimal.ONE)));
        assertThrows(IllegalArgumentException.class,()->BetSlipCalculation.quote(new BigDecimal("1.001"),List.of(BigDecimal.valueOf(2))));
    }
    @Test void acceptsExactMinimumStyleStakeAndRejectsNegativeStake() {
        assertEquals(new BigDecimal("2.00"),BetSlipCalculation.quote(new BigDecimal("1.00"),List.of(BigDecimal.valueOf(2))).potentialGrossReturns());
        assertThrows(IllegalArgumentException.class,()->BetSlipCalculation.quote(new BigDecimal("-1.00"),List.of(BigDecimal.valueOf(2))));
    }
}
