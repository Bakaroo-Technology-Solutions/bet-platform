package com.sunsetbet.modules.wallet.payment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Local-only mock adapter. It never contacts a bank, wallet, or commercial provider. */
@Component
public class MockEthiopianPaymentProvider implements PaymentProvider {
    private final byte[] secret;
    public MockEthiopianPaymentProvider(@Value("${app.payments.mock-webhook-secret:local-mock-payment-secret}") String secret){this.secret=secret.getBytes(StandardCharsets.UTF_8);}
    @Override public String providerKey(){return "MOCK_ETHIOPIA";}
    @Override public PaymentInstructions initiate(DepositCommand c){String ref="SIM-"+UUID.randomUUID();return new PaymentInstructions(ref,c.paymentMethodKey(),"SIMULATED PAYMENT ONLY. No funds are moved. Use reference "+ref+" in local development.",Instant.now().plus(Duration.ofHours(2)));}
    @Override public boolean verifyCallback(ProviderCallback c,String signature){if(signature==null||!signature.matches("[a-fA-F0-9]{64}"))return false;try{byte[] actual=HexFormat.of().parseHex(signature);Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret,"HmacSHA256"));byte[] expected=mac.doFinal(canonical(c).getBytes(StandardCharsets.UTF_8));return MessageDigest.isEqual(expected,actual);}catch(Exception e){return false;}}
    public String sign(ProviderCallback c){try{Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(secret,"HmacSHA256"));return HexFormat.of().formatHex(mac.doFinal(canonical(c).getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    public static String canonical(ProviderCallback c){return c.eventId()+"|"+c.providerTimestamp().toEpochMilli()+"|"+c.depositReference()+"|"+c.paymentReference()+"|"+c.amount().stripTrailingZeros().toPlainString()+"|"+c.currency()+"|"+c.status().toUpperCase(java.util.Locale.ROOT);}
}
