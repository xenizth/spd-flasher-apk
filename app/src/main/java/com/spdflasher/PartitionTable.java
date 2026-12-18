package com.spdflasher;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The phone's partition table, read with spd_dump's "p" command and kept so flashes can be checked against it.
 * Lines look like "   5 boot                  64MB"; spd_dump prints whole MiB. No Android dependency.
 */
final class PartitionTable {
    private PartitionTable() {}

    private static final Pattern SAFE = Pattern.compile("^[a-z0-9_]{1,40}$");

    /**
     * The file that holds the sizes of one device profile, e.g. partitions-ums9230-infinix.txt.
     * Each profile keeps its own sizes, so a table read from one phone is never used for another.
     * Returns null when a name is missing or contains anything unexpected.
     */
    static String fileName(String chip, String brand) {
        if (chip == null || brand == null) return null;
        if (!SAFE.matcher(chip).matches() || !SAFE.matcher(brand).matches()) return null;
        return "partitions-" + chip + "-" + brand + ".txt";
    }

    private static final Pattern LINE = Pattern.compile("^\\s*\\d+\\s+([A-Za-z0-9_\\-]+)\\s+(\\d+)MB\\s*$");

    /** name -> size in whole MiB, in the order printed. */
    static Map<String, Long> parse(String log) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (log == null) return out;
        for (String line : log.split("\\r?\\n")) {
            Matcher m = LINE.matcher(line);
            if (m.matches()) out.put(m.group(1), Long.parseLong(m.group(2)));
        }
        return out;
    }

    static void save(File f, Map<String, Long> table) throws IOException {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, Long> e : table.entrySet()) w.write(e.getKey() + " " + e.getValue() + "\n");
        }
    }

    static Map<String, Long> load(File f) {
        Map<String, Long> out = new LinkedHashMap<>();
        if (!f.isFile()) return out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.trim().split("\\s+");
                if (p.length != 2) continue;
                try {
                    out.put(p[0], Long.parseLong(p[1]));
                } catch (NumberFormatException ignored) {
                    // a damaged line is skipped; the rest of the table still works
                }
            }
        } catch (IOException e) {
            return new LinkedHashMap<>();
        }
        return out;
    }

    /**
     * @return null when the image fits, or when the partition is not in the table; otherwise a message for the user.
     * spd_dump rounds sizes down to whole MiB, so the real partition can be up to 1 MiB bigger than printed.
     */
    static String sizeProblem(Map<String, Long> table, String part, long bytes) {
        Long mb = table.get(part);
        if (mb == null) return null;
        long limit = (mb + 1) << 20;
        if (bytes <= limit) return null;
        long needMb = (bytes + (1L << 20) - 1) >> 20;
        return part + ": the image is " + needMb + " MB but the partition is " + mb + " MB.";
    }
}
