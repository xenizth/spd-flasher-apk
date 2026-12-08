package com.spdflasher;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks a partition-list XML the way spd_dump's strict parser does, so a bad file is rejected up front
 * instead of aborting in the middle of a repartition. No Android dependency.
 */
final class PartitionXml {
    private PartitionXml() {}

    static final int MAX_PARTITIONS = 128;

    private static final Pattern XML_PART = Pattern.compile(
            "^<Partition id=\"([^\"]{1,35})\" size=\"(0[xX][0-9a-fA-F]+|[0-9]+)\"/>$");
    private static final Pattern TAG = Pattern.compile("<[^>]*>");

    /**
     * @return a human-readable partition summary
     * @throws IllegalArgumentException with the message to show the user when the XML is not acceptable
     */
    static String summarize(String text) {
        if (text.indexOf('\0') >= 0) throw new IllegalArgumentException("XML contains a zero byte");
        text = text.replaceAll("(?s)<!--.*?-->", "");
        int a = text.indexOf("<Partitions>"), b = text.indexOf("</Partitions>");
        if (a < 0 || b < a || text.indexOf("<Partitions>", a + 1) >= 0)
            throw new IllegalArgumentException("XML needs exactly one <Partitions> ... </Partitions> block");
        String body = text.substring(a + 12, b);
        Matcher tags = TAG.matcher(body);
        StringBuilder sb = new StringBuilder();
        int count = 0, last = 0;
        long totalMb = 0;
        boolean unlimited = false;
        while (tags.find()) {
            if (!body.substring(last, tags.start()).trim().isEmpty())
                throw new IllegalArgumentException("XML has stray text between partitions");
            last = tags.end();
            Matcher m = XML_PART.matcher(tags.group());
            if (!m.matches())
                throw new IllegalArgumentException("Line not accepted by spd_dump (use exactly <Partition id=\"x\" size=\"N\"/>): "
                        + tags.group());
            long size;
            try {
                String sz = m.group(2);
                size = sz.toLowerCase(Locale.US).startsWith("0x") ? Long.parseLong(sz.substring(2), 16) : Long.parseLong(sz);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Bad size in " + tags.group());
            }
            count++;
            if (count > MAX_PARTITIONS) throw new IllegalArgumentException("More than " + MAX_PARTITIONS + " partitions");
            if (size == 0xffffffffL) { unlimited = true; sb.append(m.group(1)).append("  (rest of storage)\n"); }
            else { totalMb += size; sb.append(m.group(1)).append("  ").append(size).append(" MB\n"); }
        }
        if (!body.substring(last).trim().isEmpty())
            throw new IllegalArgumentException("XML has stray text after the last partition");
        if (count == 0) throw new IllegalArgumentException("No <Partition> entries found");
        return count + " partitions, " + totalMb + " MB" + (unlimited ? " + remainder" : "") + "\n\n" + sb;
    }
}
