package com.spdflasher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.TimeZone;

import org.junit.Test;

public class HistoryTest {

    private static java.util.List<String> args(String... a) { return Arrays.asList(a); }

    @Test public void summaryKeepsCommandsAndDropsLoaderAndPaths() {
        String s = History.summarize(args("--verbose", "1", "fdl", "/data/loaders/fdl1.bin", "0x65000800",
                "fdl", "/data/loaders/fdl2.bin", "0x9efffe00", "exec", "path", "/work",
                "r", "boot", "path", "/backups", "r", "vbmeta", "reset"));
        assertEquals("r boot, r vbmeta, reset", s);
    }

    @Test public void summaryKeepsFileNamesForWrites() {
        String s = History.summarize(args("fdl", "/x/fdl1.bin", "0x1", "path", "/w",
                "w", "boot", "/storage/emulated/0/SPD/boot.img", "reboot-fastboot"));
        assertEquals("w boot boot.img, reboot-fastboot", s);
    }

    @Test public void summaryOfNothingIsMarked() {
        assertEquals("(no commands)", History.summarize(args("--verbose", "1", "fdl", "/a", "0x1")));
    }

    @Test public void lineHasTimeResultDurationAndSummary() {
        // 2026-12-08 12:00:00 UTC
        long t = 1796731200000L;
        String line = History.line(t, TimeZone.getTimeZone("UTC"), "ok", 65_400, "r boot");
        assertEquals("2026-12-08 12:00:00  ok  65s  r boot", line);
    }

    @Test public void tabsAndNewlinesCannotBreakTheLine() {
        String line = History.line(0, TimeZone.getTimeZone("UTC"), "failed\t(exit 1)", 0, "r boot\nx");
        assertFalse(line.contains("\n"));
        assertFalse(line.contains("\t"));
    }

    @Test public void appendKeepsOnlyTheNewestLines() {
        String stored = "";
        for (int i = 0; i < History.MAX_LINES + 5; i++) stored = History.appendTrimmed(stored, "line " + i);
        String[] lines = stored.trim().split("\n");
        assertEquals(History.MAX_LINES, lines.length);
        assertEquals("line " + (History.MAX_LINES + 4), lines[lines.length - 1]);
        assertEquals("line 5", lines[0]);
    }

    @Test public void newestFirstReversesTheOrder() {
        String shown = History.newestFirst("first\nsecond\n\nthird\n");
        assertEquals("third\nsecond\nfirst", shown);
    }

    @Test public void newestFirstOfNothingIsEmpty() {
        assertTrue(History.newestFirst(null).isEmpty());
        assertTrue(History.newestFirst("").isEmpty());
    }
}
