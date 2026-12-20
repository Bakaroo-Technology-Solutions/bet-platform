package com.sunsetbet.modules.identity;

import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
class MfaCipher {
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    MfaCipher(@Value("${app.security.mfa-encryption-key-base64:}") String encoded) {
        byte[] bytes = AuthTokenService.decodeSecret(encoded, "AUTH_MFA_ENCRYPTION_KEY_BASE64");
        if (bytes.length != 32) throw new IllegalStateException("AUTH_MFA_ENCRYPTION_KEY_BASE64 must decode to exactly 32 bytes");
        this.key = new SecretKeySpec(bytes, "AES");
    }

    byte[] encrypt(String plain) {
        try {
            byte[] nonce = new byte[12]; random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal(plain.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] result = Arrays.copyOf(nonce, nonce.length + encrypted.length);
            System.arraycopy(encrypted, 0, result, nonce.length, encrypted.length);
            return result;
        } catch (Exception exception) { throw new IllegalStateException("Unable to protect MFA secret", exception); }
    }

    String decrypt(byte[] ciphertext) {
        try {
            byte[] nonce = Arrays.copyOfRange(ciphertext, 0, 12);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, nonce));
            return new String(cipher.doFinal(ciphertext, 12, ciphertext.length - 12), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception exception) { throw new IllegalStateException("Unable to read MFA secret", exception); }
    }
}
