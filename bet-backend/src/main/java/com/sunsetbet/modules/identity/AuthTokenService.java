package com.sunsetbet.modules.identity;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;
import com.nimbusds.jose.jwk.source.ImmutableSecret;

@Component
public class AuthTokenService {
    private final JwtEncoder encoder;
    private final Duration accessTtl;

    AuthTokenService(@Value("${app.security.jwt-secret-base64:}") String secretBase64,
                     @Value("${app.security.access-token-ttl:PT5M}") Duration accessTtl) {
        byte[] key = decodeSecret(secretBase64, "AUTH_JWT_SECRET_BASE64");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.accessTtl = accessTtl;
    }

    public String issueAccessToken(long userId, String sessionId, Collection<String> authorities,
                                   Collection<String> roles, boolean mfaVerified) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer("sunset-bet").subject(Long.toString(userId))
                .issuedAt(now).expiresAt(now.plus(accessTtl)).id(UUID.randomUUID().toString())
                .claim("sid", sessionId).claim("authorities", List.copyOf(authorities))
                .claim("roles", List.copyOf(roles)).claim("mfa", mfaVerified).build();
        return encoder.encode(JwtEncoderParameters.from(
                org.springframework.security.oauth2.jwt.JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    public long accessTtlSeconds() { return accessTtl.toSeconds(); }

    static byte[] decodeSecret(String base64, String name) {
        try {
            byte[] key = java.util.Base64.getDecoder().decode(base64);
            if (key.length < 32) throw new IllegalArgumentException();
            return key;
        } catch (RuntimeException exception) {
            throw new IllegalStateException(name + " must be configured as Base64 encoding of at least 32 random bytes");
        }
    }
}
