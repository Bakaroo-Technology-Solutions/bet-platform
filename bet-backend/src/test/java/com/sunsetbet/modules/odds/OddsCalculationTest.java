package com.sunsetbet.modules.odds;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class OddsCalculationTest {
    @Test void canonicalDecimalPricesUseFivePlacesAndHalfUp(){
        assertThat(OddsCalculation.canonical(new BigDecimal("2.123455"))).isEqualByComparingTo("2.12346");
        assertThat(OddsCalculation.canonical(new BigDecimal("2.1234500"))).isEqualByComparingTo("2.12345");
    }
    @Test void rejectsOddsOutsideRangeOrPrecision(){
        assertThatThrownBy(()->OddsCalculation.canonical(new BigDecimal("1.00000"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->OddsCalculation.canonical(new BigDecimal("1000.00001"))).isInstanceOf(IllegalArgumentException.class);
        assertThat(OddsCalculation.canonical(new BigDecimal("2.123456"))).isEqualByComparingTo("2.12346");
    }
    @Test void marginCalculationNormalizesImpliedProbabilityAndRoundsExplicitly(){
        List<BigDecimal> adjusted=OddsCalculation.applyMargin(List.of(new BigDecimal("1.90"),new BigDecimal("3.50"),new BigDecimal("4.10")),new BigDecimal("0.050000"));
        assertThat(adjusted).containsExactly(new BigDecimal("1.91074"),new BigDecimal("3.51978"),new BigDecimal("4.12317"));
        BigDecimal overround=adjusted.stream().map(o->BigDecimal.ONE.divide(o,10,OddsCalculation.ROUNDING)).reduce(BigDecimal.ZERO,BigDecimal::add);
        assertThat(overround).isBetween(new BigDecimal("1.04999"),new BigDecimal("1.05001"));
    }
    @Test void supportsFairProviderOddsAndRejectsInvalidOutcomeSetsAndMargins(){
        assertThat(OddsCalculation.applyMargin(List.of(new BigDecimal("2"),new BigDecimal("2")),BigDecimal.ZERO)).containsExactly(new BigDecimal("2.00000"),new BigDecimal("2.00000"));
        assertThatThrownBy(()->OddsCalculation.applyMargin(List.of(new BigDecimal("2")),BigDecimal.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->OddsCalculation.applyMargin(List.of(new BigDecimal("1.9"),new BigDecimal("3.5")),new BigDecimal("0.6"))).isInstanceOf(IllegalArgumentException.class);
    }
}
