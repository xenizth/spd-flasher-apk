package com.spdflasher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class PartitionXmlTest {

    private static String doc(String... partitionLines) {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\"?>\n<Partitions>\n");
        for (String l : partitionLines) sb.append(l).append('\n');
        return sb.append("</Partitions>\n").toString();
    }

    private static void assertRejected(String xml, String expectedPart) {
        try {
            PartitionXml.summarize(xml);
            fail("expected IllegalArgumentException containing: " + expectedPart);
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains(expectedPart));
        }
    }

    @Test public void summarisesAValidTable() {
        String s = PartitionXml.summarize(doc(
                "<Partition id=\"splloader\" size=\"1\"/>",
                "<Partition id=\"boot\" size=\"0x40\"/>",
                "<Partition id=\"userdata\" size=\"0xFFFFFFFF\"/>"));
        assertTrue(s, s.startsWith("3 partitions, 65 MB + remainder\n"));
        assertTrue(s, s.contains("splloader  1 MB"));
        assertTrue(s, s.contains("boot  64 MB"));
        assertTrue(s, s.contains("userdata  (rest of storage)"));
    }

    @Test public void tableWithoutRemainderHasNoPlusRemainder() {
        String s = PartitionXml.summarize(doc("<Partition id=\"a\" size=\"10\"/>", "<Partition id=\"b\" size=\"20\"/>"));
        assertTrue(s, s.startsWith("2 partitions, 30 MB\n"));
    }

    @Test public void commentsAreIgnored() {
        String s = PartitionXml.summarize("<Partitions><!-- <Partition id=\"x\" size=\"1\"/> -->"
                + "<Partition id=\"boot\" size=\"5\"/></Partitions>");
        assertTrue(s, s.startsWith("1 partitions, 5 MB"));
    }

    @Test public void rejectsMissingOrDuplicatePartitionsBlock() {
        assertRejected("<Partition id=\"a\" size=\"1\"/>", "exactly one");
        assertRejected("<Partitions><Partition id=\"a\" size=\"1\"/></Partitions><Partitions></Partitions>", "exactly one");
        assertRejected("</Partitions><Partitions>", "exactly one");
    }

    @Test public void rejectsLinesSpdDumpWouldNotAccept() {
        assertRejected(doc("<Partition id=\"a\"  size=\"1\"/>"), "not accepted");          // two spaces
        assertRejected(doc("<Partition size=\"1\" id=\"a\"/>"), "not accepted");           // attribute order
        assertRejected(doc("<Partition id=\"a\" size=\"1\"></Partition>"), "not accepted");
        assertRejected(doc("<Partition id=\"a\" size=\"-1\"/>"), "not accepted");
        assertRejected(doc("<Partition id=\"\" size=\"1\"/>"), "not accepted");
        assertRejected(doc("<Partition id=\"" + new String(new char[36]).replace('\0', 'x') + "\" size=\"1\"/>"), "not accepted");
    }

    @Test public void rejectsStrayText() {
        assertRejected("<Partitions>oops<Partition id=\"a\" size=\"1\"/></Partitions>", "stray text between");
        assertRejected("<Partitions><Partition id=\"a\" size=\"1\"/>oops</Partitions>", "stray text after");
    }

    @Test public void rejectsEmptyTableAndZeroBytes() {
        assertRejected("<Partitions></Partitions>", "No <Partition> entries");
        assertRejected("<Partitions>\0</Partitions>", "zero byte");
    }

    @Test public void rejectsAnImpossibleDecimalSize() {
        assertRejected(doc("<Partition id=\"a\" size=\"99999999999999999999\"/>"), "Bad size");
    }

    @Test public void limitsTheNumberOfPartitions() {
        String[] lines = new String[PartitionXml.MAX_PARTITIONS + 1];
        for (int i = 0; i < lines.length; i++) lines[i] = "<Partition id=\"p" + i + "\" size=\"1\"/>";
        assertRejected(doc(lines), "More than 128");

        String[] ok = new String[PartitionXml.MAX_PARTITIONS];
        for (int i = 0; i < ok.length; i++) ok[i] = "<Partition id=\"p" + i + "\" size=\"1\"/>";
        assertEquals(true, PartitionXml.summarize(doc(ok)).startsWith("128 partitions, 128 MB"));
    }
}
