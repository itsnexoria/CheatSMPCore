package xyz.nexoria.cheatsmp.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class UtilTest {
    @Test
    void wrapKeepsWordsWholeAndWithinWidth() {
        List<String> lines = TextWrap.lines("the quick brown fox jumps over the lazy dog", 15);
        assertEquals(List.of("the quick brown", "fox jumps over", "the lazy dog"), lines);
        assertTrue(lines.stream().allMatch(l -> l.length() <= 15));
    }

    @Test
    void wrapHandlesLongWordsAndBlankText() {
        assertEquals(List.of("supercalifragilistic"), TextWrap.lines("supercalifragilistic", 10));
        assertTrue(TextWrap.lines("   ", 10).isEmpty());
    }

    @Test
    void ipHashIsStableSaltedAndHidesTheAddress() {
        String a = IpHash.of("salt", "203.0.113.7");
        assertEquals(a, IpHash.of("salt", "203.0.113.7"));
        assertNotEquals(a, IpHash.of("other", "203.0.113.7"));
        assertNotEquals(a, IpHash.of("salt", "203.0.113.8"));
        assertEquals(32, a.length());
        assertFalse(a.contains("203"));
    }

    @Test
    void auditTailIsNewestFirstAndFilters(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("audit.log");
        Files.writeString(file, "t1 ban alice\nt2 note bob\n\nt3 BAN carol\n");
        assertEquals(List.of("t3 BAN carol", "t2 note bob", "t1 ban alice"), AuditTail.read(file, 10, null));
        assertEquals(List.of("t3 BAN carol", "t1 ban alice"), AuditTail.read(file, 10, "ban"));
        assertEquals(List.of("t3 BAN carol"), AuditTail.read(file, 1, ""));
        assertTrue(AuditTail.read(dir.resolve("missing.log"), 5, null).isEmpty());
    }
}
