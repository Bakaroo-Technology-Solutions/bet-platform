package com.sunsetbet.modules.wallet;

import static org.junit.jupiter.api.Assertions.*;
import com.sunsetbet.modules.wallet.payment.MockEthiopianPaymentProvider;
import com.sunsetbet.modules.wallet.payment.PaymentProvider;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class MockPaymentProviderTest {
    @Test void signsCallbacksAndRejectsTamperingAndWrongSecrets(){var p=new MockEthiopianPaymentProvider("test-secret");var callback=new PaymentProvider.ProviderCallback("event-1",Instant.now(),"SIM-123","bank-ref",new BigDecimal("20.00"),"ETB","SUCCESS");String signature=p.sign(callback);assertTrue(p.verifyCallback(callback,signature));assertFalse(p.verifyCallback(new PaymentProvider.ProviderCallback("event-1",callback.providerTimestamp(),"SIM-123","other-ref",callback.amount(),"ETB","SUCCESS"),signature));assertFalse(new MockEthiopianPaymentProvider("other-secret").verifyCallback(callback,signature));}
    @Test void mockInitiationNeverClaimsToMoveRealFunds(){var p=new MockEthiopianPaymentProvider("test-secret");var instructions=p.initiate(new PaymentProvider.DepositCommand(3,7,new BigDecimal("10.00"),"ETB","MOBILE_MONEY"));assertTrue(instructions.instructions().contains("SIMULATED PAYMENT ONLY"));assertTrue(instructions.externalPaymentReference().startsWith("SIM-"));}
}
