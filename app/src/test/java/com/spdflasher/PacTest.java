package com.spdflasher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** Tests the .pac parser against small synthetic packages built here (same layout the parser reads). */
public class PacTest {
    private static final int HDR = 2124, ENT = 2580;

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    /** One file stored in the synthetic package. */
    private static final class Item {
        final String id, name;
        final byte[] data;
        final int flag;
        Item(String id, String name, byte[] data, int flag) {
            this.id = id; this.name = name; this.data = data; this.flag = flag;
        }
    }

    private static void putLe32(byte[] b, int off, int v) {
        b[off] = (byte) v; b[off + 1] = (byte) (v >>> 8); b[off + 2] = (byte) (v >>> 16); b[off + 3] = (byte) (v >>> 24);
    }

    private static void putUtf16(byte[] b, int off, String s) {
        for (int i = 0; i < s.length(); i++) {
            b[off + 2 * i] = (byte) s.charAt(i);
            b[off + 2 * i + 1] = (byte) (s.charAt(i) >>> 8);
        }
    }

    private static Item scheme(String filesXml) {
        String xml = "<Scheme>" + filesXml + "</Scheme>";
        return new Item("XML", "scheme.xml", xml.getBytes(StandardCharsets.UTF_8), 1);
    }

    private static byte[] bytes(int n, int seed) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) (seed + i);
        return b;
    }

    /** Offset where the first item's payload starts for a package with {@code count} items. */
    private static long dataStart(int count) {
        return HDR + (long) count * ENT;
    }

    private File build(List<Item> items) throws IOException {
        int count = items.size();
        byte[] h = new byte[HDR];
        putLe32(h, 0x844, 0xFFFafffa);
        putLe32(h, 0x434, count);
        putLe32(h, 0x438, HDR);
        putUtf16(h, 0x34, "TestProduct");
        File f = tmp.newFile();
        long off = dataStart(count);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(h);
            long cur = off;
            for (Item it : items) {
                byte[] e = new byte[ENT];
                putUtf16(e, 4, it.id);
                putUtf16(e, 0x204, it.name);
                putLe32(e, 0x5FC, (int) ((long) it.data.length >>> 32));
                putLe32(e, 0x604, it.data.length);
                putLe32(e, 0x600, (int) (cur >>> 32));
                putLe32(e, 0x610, (int) cur);
                putLe32(e, 0x608, it.flag);
                out.write(e);
                cur += it.data.length;
            }
            for (Item it : items) out.write(it.data);
        }
        return f;
    }

    private static String message(Throwable t) {
        return String.valueOf(t.getMessage());
    }

    // ------------------------------------------------------------ rejects bad input

    @Test public void tooSmallFileIsRejected() throws Exception {
        File f = tmp.newFile();
        Files.write(f.toPath(), new byte[100]);
        try {
            Pac.parse(f);
            fail("expected IOException");
        } catch (IOException e) {
            assertTrue(message(e), message(e).contains("too small"));
        }
    }

    @Test public void wrongMagicIsRejected() throws Exception {
        File f = tmp.newFile();
        Files.write(f.toPath(), new byte[HDR + ENT]);
        try {
            Pac.parse(f);
            fail("expected IOException");
        } catch (IOException e) {
            assertTrue(message(e), message(e).contains("magic"));
        }
    }

    @Test public void missingFileIsRejected() {
        try {
            Pac.parse(new File(tmp.getRoot(), "nope.pac"));
            fail("expected IOException");
        } catch (IOException e) {
            assertTrue(message(e), message(e).contains("gone"));
        }
    }

    @Test public void packageWithoutSchemeXmlIsRejected() throws Exception {
        List<Item> items = new ArrayList<>();
        items.add(new Item("BOOT", "boot.img", bytes(16, 1), 1));
        try {
            Pac.parse(build(items));
            fail("expected IOException");
        } catch (IOException e) {
            assertTrue(message(e), message(e).contains("scheme XML"));
        }
    }

    @Test public void truncatedPackageIsRejected() throws Exception {
        List<Item> items = new ArrayList<>();
        items.add(scheme("<File id=\"BOOT\" type=\"CODE\"><Block id=\"boot\"/></File>"));
        items.add(new Item("BOOT", "boot.img", bytes(16, 1), 1));
        File f = build(items);
        try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
            r.setLength(r.length() - 4);   // the last image now runs past the end of the file
        }
        try {
            Pac.parse(f);
            fail("expected IOException");
        } catch (IOException e) {
            assertTrue(message(e), message(e).contains("outside the package"));
        }
    }

    // ------------------------------------------------------------ builds the flash plan

    @Test public void dataImageBecomesWriteOfItsPartition() throws Exception {
        byte[] boot = bytes(16, 7);
        List<Item> items = new ArrayList<>();
        items.add(scheme("<File id=\"BOOT\" type=\"CODE\"><Block id=\"boot\"/></File>"));
        items.add(new Item("BOOT", "boot.img", boot, 1));
        Pac.Plan plan = Pac.parse(build(items));

        assertEquals("TestProduct", plan.product);
        assertEquals("scheme.xml", plan.xmlName);
        assertEquals(1, plan.ops.size());
        Pac.Op op = plan.ops.get(0);
        assertEquals("boot", op.part);
        assertEquals("boot.img", op.fileName);
        assertFalse(op.erase);
        assertEquals(16, op.size);
        // payloads follow the directory in order: the scheme XML first, then boot.img
        long xmlLen = items.get(0).data.length;
        assertEquals(dataStart(2) + xmlLen, op.offset);
        assertEquals(1, plan.writes());
        assertEquals(0, plan.erases());
    }

    @Test public void eraseOnlyEntryBecomesEraseOp() throws Exception {
        List<Item> items = new ArrayList<>();
        items.add(scheme("<File id=\"ERASE_UD\" type=\"EraseFlash\"><Block id=\"userdata\"/></File>"));
        Pac.Plan plan = Pac.parse(build(items));

        assertEquals(1, plan.ops.size());
        Pac.Op op = plan.ops.get(0);
        assertTrue(op.erase);
        assertEquals("userdata", op.part);
        assertEquals(-1, op.offset);
        assertEquals(0, op.size);
        assertEquals(0, plan.writes());
        assertEquals(1, plan.erases());
    }

    @Test public void loaderEntriesAreIgnoredWithANote() throws Exception {
        List<Item> items = new ArrayList<>();
        items.add(scheme("<File id=\"FDL\" type=\"FDL1\"><Block id=\"fdl1\"/></File>"
                + "<File id=\"BOOT\" type=\"CODE\"><Block id=\"boot\"/></File>"));
        items.add(new Item("FDL", "fdl1.bin", bytes(8, 3), 1));
        items.add(new Item("BOOT", "boot.img", bytes(16, 1), 1));
        Pac.Plan plan = Pac.parse(build(items));

        assertEquals(1, plan.ops.size());
        assertEquals("boot", plan.ops.get(0).part);
        boolean noted = false;
        for (String n : plan.notes) if (n.contains("ignored")) noted = true;
        assertTrue("expected a note about the ignored loader: " + plan.notes, noted);
    }

    @Test public void mandatoryImageMissingFromPackageFails() throws Exception {
        List<Item> items = new ArrayList<>();
        items.add(scheme("<File id=\"SYSTEM\" type=\"CODE\"><CheckFlag>1</CheckFlag><Block id=\"system\"/></File>"));
        try {
            Pac.parse(build(items));
            fail("expected IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue(message(e), message(e).contains("SYSTEM"));
        }
    }

    @Test public void optionalImageMissingFromPackageIsSkipped() throws Exception {
        List<Item> items = new ArrayList<>();
        items.add(scheme("<File id=\"CACHE\" type=\"CODE\"><Block id=\"cache\"/></File>"
                + "<File id=\"BOOT\" type=\"CODE\"><Block id=\"boot\"/></File>"));
        items.add(new Item("BOOT", "boot.img", bytes(16, 1), 1));
        Pac.Plan plan = Pac.parse(build(items));

        assertEquals(1, plan.ops.size());
        assertEquals("boot", plan.ops.get(0).part);
        boolean noted = false;
        for (String n : plan.notes) if (n.contains("CACHE")) noted = true;
        assertTrue("expected a skip note for CACHE: " + plan.notes, noted);
    }

    @Test public void partitionNamesWithPathCharactersAreNeverUsed() throws Exception {
        // A block id such as "../../x" must not become a partition name (it ends up on a command line and in paths).
        List<Item> items = new ArrayList<>();
        items.add(scheme("<File id=\"EVIL\" type=\"CODE\"><Block id=\"../../x\"/></File>"
                + "<File id=\"BOOT\" type=\"CODE\"><Block id=\"boot\"/></File>"));
        items.add(new Item("EVIL", "evil.img", bytes(8, 9), 1));
        items.add(new Item("BOOT", "boot.img", bytes(16, 1), 1));
        Pac.Plan plan = Pac.parse(build(items));

        assertEquals(1, plan.ops.size());
        assertEquals("boot", plan.ops.get(0).part);
    }

    @Test public void schemeWithNothingToFlashFails() throws Exception {
        List<Item> items = new ArrayList<>();
        items.add(scheme("<File id=\"FDL\" type=\"FDL1\"><Block id=\"fdl1\"/></File>"));
        try {
            Pac.parse(build(items));
            fail("expected IOException");
        } catch (IOException e) {
            assertTrue(message(e), message(e).contains("nothing to flash"));
        }
    }

    // ------------------------------------------------------------ extraction

    @Test public void extractWritesExactlyTheImageBytes() throws Exception {
        byte[] boot = bytes(5000, 11);
        List<Item> items = new ArrayList<>();
        items.add(scheme("<File id=\"BOOT\" type=\"CODE\"><Block id=\"boot\"/></File>"));
        items.add(new Item("BOOT", "boot.img", boot, 1));
        File pac = build(items);
        Pac.Op op = Pac.parse(pac).ops.get(0);

        File out = tmp.newFile();
        Pac.extract(pac, op, out);
        assertArrayEquals(boot, Files.readAllBytes(out.toPath()));
    }

    @Test public void extractRejectsAnOpOutsideThePackage() throws Exception {
        List<Item> items = new ArrayList<>();
        items.add(scheme("<File id=\"BOOT\" type=\"CODE\"><Block id=\"boot\"/></File>"));
        items.add(new Item("BOOT", "boot.img", bytes(16, 1), 1));
        File pac = build(items);
        Pac.Op bad = new Pac.Op("boot", "boot.img", false, 10_000_000L, 16);
        try {
            Pac.extract(pac, bad, tmp.newFile());
            fail("expected IOException");
        } catch (IOException e) {
            assertTrue(message(e), message(e).contains("outside the package"));
        }
    }
}
