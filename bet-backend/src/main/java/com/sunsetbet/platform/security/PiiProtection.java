package com.sunsetbet.platform.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Field encryption and keyed lookup tokens for customer PII. */
@Component
public class PiiProtection {
    private static final java.security.SecureRandom RANDOM = new java.security.SecureRandom();
    private final String encryptionKey;
    private final String lookupKey;

    public PiiProtection(@Value("${app.security.pii-encryption-key-base64:}") String encryptionKey,
            @Value("${app.security.pii-lookup-key-base64:}") String lookupKey) {
        this.encryptionKey = encryptionKey;
        this.lookupKey = lookupKey;
    }

    public byte[] encrypt(String value) {
        if (value == null) return null;
        try {
            byte[] key = Base64.getDecoder().decode(require(encryptionKey, "AUTH_PII_ENCRYPTION_KEY_BASE64"));
            byte[] nonce = new byte[12];
            RANDOM.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] result = new byte[nonce.length + encrypted.length];
            System.arraycopy(nonce, 0, result, 0, nonce.length);
            System.arraycopy(encrypted, 0, result, nonce.length, encrypted.length);
            return result;
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Customer PII encryption is unavailable", e);
        }
    }

    public String decrypt(byte[] value) {
        if (value == null) return null;
        try {
            byte[] key = Base64.getDecoder().decode(require(encryptionKey, "AUTH_PII_ENCRYPTION_KEY_BASE64"));
            byte[] nonce = java.util.Arrays.copyOfRange(value, 0, 12);
            byte[] ciphertext = java.util.Arrays.copyOfRange(value, 12, value.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Customer PII cannot be decrypted", e);
        }
    }

    public String lookup(String value) {
        return lookup(value,true);
    }

    /** Case-sensitive keyed lookup for opaque device credentials such as push tokens. */
    public String lookupExact(String value) {
        return lookup(value,false);
    }

    private String lookup(String value,boolean normalize) {
        if (value == null || value.isBlank()) return null;
        if (lookupKey == null || lookupKey.isBlank()) return null;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(Base64.getDecoder().decode(require(lookupKey, "AUTH_PII_LOOKUP_KEY_BASE64")), "HmacSHA256"));
            String input=normalize?value.trim().toLowerCase():value;
            return java.util.HexFormat.of().formatHex(mac.doFinal(input.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("Customer PII lookup is unavailable", e);
        }
    }

    public void requireConfigured() {
        require(encryptionKey, "AUTH_PII_ENCRYPTION_KEY_BASE64");
        require(lookupKey, "AUTH_PII_LOOKUP_KEY_BASE64");
        byte[] key=Base64.getDecoder().decode(encryptionKey);
        if (key.length != 16 && key.length != 24 && key.length != 32) throw new IllegalStateException("AUTH_PII_ENCRYPTION_KEY_BASE64 must decode to 16, 24, or 32 bytes");
        if (Base64.getDecoder().decode(lookupKey).length < 32) throw new IllegalStateException("AUTH_PII_LOOKUP_KEY_BASE64 must decode to at least 32 bytes");
    }

    private static String require(String value, String name) {
        if (value == null || value.isBlank()) throw new IllegalStateException(name + " must be configured before customer PII is processed");
        return value;
    }
}
