package com.sunsetbet.platform.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.Test;

class PiiProtectionTest {
    private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);

    @Test
    void encryptsPiiAndUsesStableKeyedLookup() {
        PiiProtection protection = new PiiProtection(KEY, KEY);
        byte[] first = protection.encrypt("Example Person");
        byte[] second = protection.encrypt("Example Person");
        assertThat(first).isNotEqualTo(second);
        assertThat(protection.decrypt(first)).isEqualTo("Example Person");
        assertThat(protection.lookup(" PLAYER@EXAMPLE.COM ")).isEqualTo(protection.lookup("player@example.com"));
        assertThat(protection.lookupExact("PushTokenCaseSensitive")).isNotEqualTo(protection.lookupExact("pushtokencasesensitive"));
        assertThat(new String(first, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("Example Person");
    }

    @Test
    void refusesToProcessCustomerPiiWithoutIndependentKeys() {
        PiiProtection protection = new PiiProtection("", "");
        assertThatThrownBy(protection::requireConfigured).isInstanceOf(IllegalStateException.class);
    }
}
