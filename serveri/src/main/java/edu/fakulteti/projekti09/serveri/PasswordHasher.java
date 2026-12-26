package edu.fakulteti.projekti09.serveri;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class PasswordHasher {
    private static final int ITERATIONS = 600_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte[] DUMMY_SALT = new byte[16];

    record Hash(byte[] salt, byte[] value, int iterations) {}

    Hash create(String password) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return new Hash(salt, derive(password, salt, ITERATIONS), ITERATIONS);
    }

    boolean verify(String password, Hash stored) {
        byte[] derived = derive(password, stored == null ? DUMMY_SALT : stored.salt(),
            stored == null ? ITERATIONS : stored.iterations());
        try {
            return stored != null && MessageDigest.isEqual(derived, stored.value());
        } finally {
            Arrays.fill(derived, (byte) 0);
        }
    }

    private byte[] derive(String password, byte[] salt, int iterations) {
        char[] characters = password.toCharArray();
        var key = new PBEKeySpec(characters, salt, iterations, 256);
        Arrays.fill(characters, '\0');
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).getEncoded();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("PBKDF2 nuk është në dispozicion.", ex);
        } finally {
            key.clearPassword();
        }
    }
}
