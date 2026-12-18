package com.spdflasher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PartitionTableTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static final String LOG =
            "[1] splloader, 1\n"
            + "  1                              splloader        1MB\n"
            + "  2                                   boot       64MB\n"
            + "  3                                 system     3072MB\n"
            + "  4                                userdata        0MB\n"
            + "something else 12MB\n";

    @Test public void parsesOnlyTableLines() {
        Map<String, Long> t = PartitionTable.parse(LOG);
        assertEquals(4, t.size());
        assertEquals(Long.valueOf(64), t.get("boot"));
        assertEquals(Long.valueOf(3072), t.get("system"));
        assertEquals(Long.valueOf(0), t.get("userdata"));
        assertNull(t.get("something"));
    }

    @Test public void parseHandlesWindowsLineEndingsAndNull() {
        assertEquals(Long.valueOf(64), PartitionTable.parse("  2 boot 64MB\r\n").get("boot"));
        assertTrue(PartitionTable.parse(null).isEmpty());
    }

    @Test public void saveAndLoadRoundTrip() throws Exception {
        Map<String, Long> t = new LinkedHashMap<>();
        t.put("boot", 64L);
        t.put("system", 3072L);
        File f = tmp.newFile("partitions.txt");
        PartitionTable.save(f, t);
        assertEquals(t, PartitionTable.load(f));
    }

    @Test public void loadSkipsDamagedLinesAndMissingFiles() throws Exception {
        File f = tmp.newFile("p.txt");
        java.nio.file.Files.write(f.toPath(), "boot 64\nbroken line here\nsystem notanumber\nvendor 128\n".getBytes("UTF-8"));
        Map<String, Long> t = PartitionTable.load(f);
        assertEquals(2, t.size());
        assertEquals(Long.valueOf(128), t.get("vendor"));
        assertTrue(PartitionTable.load(new File(tmp.getRoot(), "nope.txt")).isEmpty());
    }

    @Test public void sizeProblemRules() {
        Map<String, Long> t = new LinkedHashMap<>();
        t.put("boot", 64L);
        long mib = 1L << 20;
        assertNull(PartitionTable.sizeProblem(t, "boot", 64 * mib));          // exact fit
        assertNull(PartitionTable.sizeProblem(t, "boot", 65 * mib));          // within the rounding of spd_dump
        assertNull(PartitionTable.sizeProblem(t, "unknown", 999 * mib));      // not in the table: no check
        String msg = PartitionTable.sizeProblem(t, "boot", 66 * mib);         // too big
        assertTrue(msg, msg != null && msg.startsWith("boot:"));
    }

    @Test public void eachProfileGetsItsOwnFileName() {
        assertEquals("partitions-ums9230-infinix.txt", PartitionTable.fileName("ums9230", "infinix"));
        assertEquals("partitions-ums512-tecno.txt", PartitionTable.fileName("ums512", "tecno"));
    }

    @Test public void unsafeOrMissingProfileNamesGiveNoFile() {
        assertNull(PartitionTable.fileName(null, "infinix"));
        assertNull(PartitionTable.fileName("ums9230", null));
        assertNull(PartitionTable.fileName("../etc", "infinix"));
        assertNull(PartitionTable.fileName("ums9230", "Infinix"));
        assertNull(PartitionTable.fileName("ums 9230", "infinix"));
    }
}
