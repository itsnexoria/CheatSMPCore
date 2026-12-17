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

    @Test
    void bracketOrderPutsTopSeedsFarApart() {
        assertArrayEquals(new int[]{1, 2}, Bracket.order(2));
        assertArrayEquals(new int[]{1, 4, 2, 3}, Bracket.order(4));
        assertArrayEquals(new int[]{1, 8, 4, 5, 2, 7, 3, 6}, Bracket.order(8));
        int[] sixteen = Bracket.order(16);
        assertEquals(16, sixteen.length);
        assertEquals(1, sixteen[0]);
        assertEquals(16, sixteen[1]);
        assertEquals(java.util.stream.IntStream.rangeClosed(1, 16).sum(), java.util.Arrays.stream(sixteen).sum());
    }

    @Test
    void bracketSizeAndRounds() {
        assertEquals(2, Bracket.size(1));
        assertEquals(4, Bracket.size(3));
        assertEquals(8, Bracket.size(5));
        assertEquals(16, Bracket.size(16));
        assertEquals(3, Bracket.rounds(8));
        assertEquals(1, Bracket.rounds(2));
    }

    @Test
    void amountsUnderstandSuffixesAndRejectJunk() {
        assertEquals(1500, Amounts.parse("1500"));
        assertEquals(1500, Amounts.parse("1.5k"));
        assertEquals(2_000_000, Amounts.parse("2M"));
        assertEquals(1_000_000_000, Amounts.parse("1b"));
        assertEquals(12_345.68, Amounts.parse("12,345.678"));
        assertTrue(Double.isNaN(Amounts.parse("-5")));
        assertTrue(Double.isNaN(Amounts.parse("0")));
        assertTrue(Double.isNaN(Amounts.parse("abc")));
        assertTrue(Double.isNaN(Amounts.parse("1e9")));
        assertTrue(Double.isNaN(Amounts.parse("")));
        assertTrue(Double.isNaN(Amounts.parse(null)));
    }
}
