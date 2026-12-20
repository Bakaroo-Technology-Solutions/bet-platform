package com.sunsetbet.modules.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

class TotpAndTokenTest {
    private static final String RFC_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

    @Test
    void followsRfcTotpVectorAndRejectsInvalidCodes() {
        assertThat(Totp.code(RFC_SECRET, 1)).isEqualTo("287082");
        assertThat(Totp.verify(RFC_SECRET, "287082", 59)).isTrue();
        assertThat(Totp.verify(RFC_SECRET, "287083", 59)).isFalse();
        assertThat(Totp.verify(RFC_SECRET, "12ab", 59)).isFalse();
    }

    @Test
    void accessTokensAreSignedAndCarryPermissionAndSessionClaims() {
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        AuthTokenService issuer = new AuthTokenService(secret, java.time.Duration.ofMinutes(5));
        String encoded = issuer.issueAccessToken(17, "session-abc", List.of("PERM_AUDIT_READ"), List.of("AUDITOR"), true);
        var decoder = NimbusJwtDecoder.withSecretKey(new javax.crypto.spec.SecretKeySpec(new byte[32], "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256).build();
        var jwt = decoder.decode(encoded);
        assertThat(jwt.getSubject()).isEqualTo("17");
        assertThat(jwt.getClaimAsString("sid")).isEqualTo("session-abc");
        assertThat(jwt.getClaimAsStringList("authorities")).containsExactly("PERM_AUDIT_READ");
        assertThat(jwt.getClaimAsBoolean("mfa")).isTrue();
    }

    @Test
    void rejectsMissingOrWeakSigningSecrets() {
        assertThatThrownBy(() -> new AuthTokenService("", java.time.Duration.ofMinutes(5))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AuthTokenService(Base64.getEncoder().encodeToString(new byte[16]), java.time.Duration.ofMinutes(5))).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void mfaCipherProtectsAndAuthenticatesSecrets() {
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        MfaCipher cipher = new MfaCipher(key);
        byte[] ciphertext = cipher.encrypt(RFC_SECRET);
        assertThat(cipher.decrypt(ciphertext)).isEqualTo(RFC_SECRET);
        ciphertext[ciphertext.length - 1] ^= 0x01;
        byte[] altered = ciphertext;
        assertThatThrownBy(() -> cipher.decrypt(altered)).isInstanceOf(IllegalStateException.class);
    }
}
