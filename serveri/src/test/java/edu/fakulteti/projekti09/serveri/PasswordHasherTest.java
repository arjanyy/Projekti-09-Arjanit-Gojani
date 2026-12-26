package edu.fakulteti.projekti09.serveri;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PasswordHasherTest {
    @Test
    void perdorSaltTeNdryshemPerTeNjejtinFjalekalim() {
        String password = UUID.randomUUID().toString();
        var hasher = new PasswordHasher();
        var first = hasher.create(password);
        var second = hasher.create(password);
        assertEquals(16, first.salt().length);
        assertEquals(32, first.value().length);
        assertFalse(Arrays.equals(first.salt(), second.salt()));
        assertFalse(Arrays.equals(first.value(), second.value()));
        assertTrue(hasher.verify(password, first));
        assertFalse(hasher.verify(password + "a", first));
    }
}
