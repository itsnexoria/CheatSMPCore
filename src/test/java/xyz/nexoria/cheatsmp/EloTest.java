package xyz.nexoria.cheatsmp;

import org.junit.jupiter.api.Test;
import xyz.nexoria.cheatsmp.module.Elo;

import static org.junit.jupiter.api.Assertions.*;

class EloTest {
    @Test
    void upsetsPayMore() {
        assertEquals(16, Elo.gain(1000, 1000));
        assertTrue(Elo.gain(800, 1200) > Elo.gain(1200, 800));
        assertTrue(Elo.gain(3000, 100) >= 1);
    }
}
