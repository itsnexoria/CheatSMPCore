package xyz.nexoria.cheatsmp;

import org.junit.jupiter.api.Test;
import xyz.nexoria.cheatsmp.module.AntiFarm;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AntiFarmTest {
    @Test
    void repeatKillsInsideWindowDoNotCount() {
        AntiFarm farm = new AntiFarm();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        assertTrue(farm.tryCount(a, b, 0, 1000));
        assertFalse(farm.tryCount(a, b, 999, 1000));
        assertTrue(farm.tryCount(a, b, 1000, 1000));
        assertTrue(farm.tryCount(b, a, 1001, 1000));
        assertFalse(farm.tryCount(a, a, 5000, 1000));
    }
}
