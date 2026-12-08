package com.spdflasher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.Test;

public class UtilTest {

    // ------------------------------------------------------------ addresses

    @Test public void acceptsHexAndDecimalAddresses() {
        for (String ok : new String[]{"0x65000800", "0X1F", "0x0", "4096", "0"})
            assertTrue(ok, Util.validAddress(ok));
    }

    @Test public void rejectsMalformedAddresses() {
        for (String bad : new String[]{"", "0x", "12ab", "0xZZ", " 0x10", "0x10 ", "-5", "0x10\n", "1.5", "$100"})
            assertFalse("'" + bad + "'", Util.validAddress(bad));
        assertFalse(Util.validAddress(null));
    }

    // ------------------------------------------------------------ partition names

    @Test public void partFromNameStripsTheExtension() {
        assertEquals("boot", Util.partFromName("boot.img"));
        assertEquals("boot", Util.partFromName("boot"));
        assertEquals("vendor_boot", Util.partFromName("vendor_boot.bin"));
        assertEquals("l_fixnv1", Util.partFromName("l_fixnv1.bin"));
    }

    @Test public void partFromNameRejectsNamesThatAreNotPartitions() {
        assertNull(Util.partFromName(".hidden"));
        assertNull(Util.partFromName("my file.img"));
        assertNull(Util.partFromName("a.b.img"));       // base would be "a.b"
        assertNull(Util.partFromName("../boot.img"));
        assertNull(Util.partFromName("boot;rm.img"));
        assertNull(Util.partFromName(""));
    }

    // ------------------------------------------------------------ sizeText

    @Test public void sizeTextPicksTheRightUnit() {
        assertEquals("0 B", Util.sizeText(0));
        assertEquals("1023 B", Util.sizeText(1023));
        assertEquals("1 KB", Util.sizeText(1024));
        assertEquals("5 KB", Util.sizeText(5000));
        assertEquals("1.0 MB", Util.sizeText(1L << 20));
        assertEquals("1.5 MB", Util.sizeText((1L << 20) + (1L << 19)));
        assertEquals("1.00 GB", Util.sizeText(1L << 30));
        assertEquals("4.00 GB", Util.sizeText(4L << 30));
    }

    // ------------------------------------------------------------ tokenize / join

    @Test public void tokenizeSplitsOnWhitespace() {
        assertEquals(Arrays.asList("boot", "vbmeta", "vendor_boot"), Util.tokenize("boot  vbmeta\tvendor_boot "));
        assertEquals(Collections.<String>emptyList(), Util.tokenize("   "));
        assertEquals(Collections.<String>emptyList(), Util.tokenize(""));
    }

    @Test public void tokenizeKeepsQuotedPartsTogether() {
        assertEquals(Arrays.asList("a b", "c"), Util.tokenize("\"a b\" c"));
        assertEquals(Arrays.asList("x y", "z"), Util.tokenize("'x y' z"));
        assertEquals(Arrays.asList("ab"), Util.tokenize("a\"\"b"));
        assertEquals(Arrays.asList(""), Util.tokenize("''"));      // an empty quoted token is kept
    }

    @Test public void joinSeparatesWithCommaAndSpace() {
        List<String> l = Arrays.asList("miscdata", "prodnv", "l_fixnv1");
        assertEquals("miscdata, prodnv, l_fixnv1", Util.join(l));
        assertEquals("", Util.join(Collections.<String>emptyList()));
        assertEquals("only", Util.join(Collections.singletonList("only")));
    }
}
