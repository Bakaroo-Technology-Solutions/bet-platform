package com.sunsetbet.modules.identity;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class Totp {
    private static final String ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom RANDOM = new SecureRandom();
    private Totp() { }

    static String newSecret() {
        byte[] bytes = new byte[20]; RANDOM.nextBytes(bytes);
        StringBuilder result = new StringBuilder();
        int buffer = 0, bits = 0;
        for (byte value : bytes) {
            buffer = (buffer << 8) | (value & 0xff); bits += 8;
            while (bits >= 5) { result.append(ALPHABET.charAt((buffer >> (bits - 5)) & 31)); bits -= 5; }
        }
        if (bits > 0) result.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
        return result.toString();
    }

    static boolean verify(String secret, String code, long epochSeconds) {
        if (code == null || !code.matches("\\d{6}")) return false;
        long counter = epochSeconds / 30;
        for (long drift = -1; drift <= 1; drift++) if (code(secret, counter + drift).equals(code)) return true;
        return false;
    }

    static String code(String secret, long counter) {
        try {
            byte[] key = decode(secret);
            Mac mac = Mac.getInstance("HmacSHA1"); mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(counter).array());
            int offset = hash[hash.length - 1] & 0x0f;
            int binary = ((hash[offset] & 0x7f) << 24) | ((hash[offset + 1] & 0xff) << 16) | ((hash[offset + 2] & 0xff) << 8) | (hash[offset + 3] & 0xff);
            return String.format("%06d", binary % 1_000_000);
        } catch (Exception exception) { throw new IllegalArgumentException("Invalid TOTP secret", exception); }
    }

    private static byte[] decode(String value) {
        ByteBuffer output = ByteBuffer.allocate(value.length() * 5 / 8);
        int buffer = 0, bits = 0;
        for (char character : value.toUpperCase().toCharArray()) {
            int index = ALPHABET.indexOf(character); if (index < 0) throw new IllegalArgumentException("Invalid Base32");
            buffer = (buffer << 5) | index; bits += 5;
            if (bits >= 8) { output.put((byte) (buffer >> (bits - 8))); bits -= 8; }
        }
        return output.array();
    }
}
