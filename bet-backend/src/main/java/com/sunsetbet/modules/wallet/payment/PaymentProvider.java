package com.sunsetbet.modules.wallet.payment;

import java.math.BigDecimal;
import java.time.Instant;

/** Provider boundary. Business flows depend only on these normalized messages. */
public interface PaymentProvider {
    String providerKey();
    PaymentInstructions initiate(DepositCommand command);
    boolean verifyCallback(ProviderCallback callback, String signature);
    record DepositCommand(long depositId,long playerId,BigDecimal amount,String currency,String paymentMethodKey){}
    record PaymentInstructions(String externalPaymentReference,String paymentMethodKey,String instructions,Instant expiresAtUtc){}
    record ProviderCallback(String eventId,Instant providerTimestamp,String depositReference,String paymentReference,BigDecimal amount,String currency,String status){}
}
