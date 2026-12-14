package xyz.nexoria.cheatsmp;

import org.junit.jupiter.api.Test;
import xyz.nexoria.cheatsmp.module.Durations;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DurationsTest {
    @Test
    void parses() {
        assertEquals(1_800_000, Durations.parse("30m"));
        assertEquals(604_800_000, Durations.parse("1W"));
        assertEquals(0, Durations.parse("perm"));
        assertEquals(-1, Durations.parse("0d"));
        assertEquals(-1, Durations.parse("spam"));
    }
}
