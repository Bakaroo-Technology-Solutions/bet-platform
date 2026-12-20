package com.sunsetbet.modules.wallet.payment;

import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Manual bank instructions for evidence-backed deposits; no bank connection is made. */
@Component
public class ManualEthiopianBankProvider implements PaymentProvider {
    @Override public String providerKey(){return "MANUAL_ETHIOPIA";}
    @Override public PaymentInstructions initiate(DepositCommand c){String ref="MAN-"+c.depositId()+"-"+UUID.randomUUID();return new PaymentInstructions(ref,"BANK_TRANSFER","SIMULATED ONLY. Follow the approved test instructions and attach the payment receipt using reference "+ref+". No live bank account or transfer is configured.",Instant.now().plusSeconds(86400));}
    @Override public boolean verifyCallback(ProviderCallback c,String signature){return false;}
}
