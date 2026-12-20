package com.sunsetbet.modules.odds;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class OddsAcceptancePolicyTest {
    private final OddsAcceptancePolicy policy=new OddsAcceptancePolicy();
    @Test void unchangedQuoteCanBeAcceptedWithoutConfirmation(){assertThat(policy.acceptedPrice(new BigDecimal("2.00000"),new BigDecimal("2.00000"),false)).isEqualByComparingTo("2.00000");}
    @Test void changedQuoteRequiresExplicitConfirmation(){assertThatThrownBy(()->policy.acceptedPrice(new BigDecimal("2"),new BigDecimal("1.9"),false)).isInstanceOf(ResponseStatusException.class);}
    @Test void explicitConfirmationAcceptsOnlyTheCurrentPrice(){assertThat(policy.acceptedPrice(new BigDecimal("2"),new BigDecimal("1.9"),true)).isEqualByComparingTo("1.90000");}
}
