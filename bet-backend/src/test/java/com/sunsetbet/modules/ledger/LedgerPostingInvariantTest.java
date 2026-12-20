package com.sunsetbet.modules.ledger;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class LedgerPostingInvariantTest {
    @Test void acceptsBalancedFourLineBetReservation(){
        var lines=List.of(new LedgerPostingService.Line("PLAYER_AVAILABLE",7L,"DEBIT",new BigDecimal("25.00")),new LedgerPostingService.Line("PLAYER_RESERVED",7L,"CREDIT",new BigDecimal("25.00")),new LedgerPostingService.Line("PLAYER_RESERVED",7L,"DEBIT",new BigDecimal("25.00")),new LedgerPostingService.Line("BETTING_LIABILITY",7L,"CREDIT",new BigDecimal("25.00")));
        assertDoesNotThrow(()->LedgerPostingService.validate("ETB",lines));
    }
    @Test void rejectsUnbalancedJournal(){
        var lines=List.of(new LedgerPostingService.Line("PAYMENT_CLEARING",null,"DEBIT",new BigDecimal("10.00")),new LedgerPostingService.Line("PLAYER_AVAILABLE",1L,"CREDIT",new BigDecimal("9.99")));
        assertThrows(IllegalArgumentException.class,()->LedgerPostingService.validate("ETB",lines));
    }
    @Test void rejectsNegativeAndExcessPrecision(){
        assertThrows(IllegalArgumentException.class,()->LedgerPostingService.validate("ETB",List.of(new LedgerPostingService.Line("PAYMENT_CLEARING",null,"DEBIT",new BigDecimal("1.00001")),new LedgerPostingService.Line("OPERATOR_REVENUE",null,"CREDIT",new BigDecimal("1.00001")))));
        assertThrows(IllegalArgumentException.class,()->LedgerPostingService.validate("ETB",List.of(new LedgerPostingService.Line("PAYMENT_CLEARING",null,"DEBIT",new BigDecimal("-1")),new LedgerPostingService.Line("OPERATOR_REVENUE",null,"CREDIT",new BigDecimal("-1")))));
    }
    @Test void rejectsCurrencyAndOwnerScopeMismatch(){
        assertThrows(IllegalArgumentException.class,()->LedgerPostingService.validate("ET",List.of()));
        assertThrows(IllegalArgumentException.class,()->LedgerPostingService.validate("ETB",List.of(new LedgerPostingService.Line("PLAYER_AVAILABLE",null,"DEBIT",BigDecimal.ONE),new LedgerPostingService.Line("PAYMENT_CLEARING",null,"CREDIT",BigDecimal.ONE))));
    }
}
