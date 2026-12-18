package com.spdflasher;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Operation history: one line per finished session, kept in the app's private work folder.
 * Pure Java apart from the file helpers, which use only java.io, so they are unit tested on the JVM.
 */
final class History {
    private History() {}

    static final int MAX_LINES = 500;

    /** Words that start a new command in a spd_dump argument list. */
    private static final Set<String> VERBS = new HashSet<>(Arrays.asList(
            "r", "w", "e", "p", "print", "read_part", "write_part", "erase_part", "erase_all", "check_part",
            "w_force", "wof", "wov", "read_flash", "erase_flash", "verity", "set_active", "reset", "poweroff",
            "reboot-recovery", "reboot-fastboot", "repartition", "partition_list", "read_parts", "write_parts_a",
            "write_parts_b", "chip_uid", "baudrate", "firstmode", "slot"));

    /**
     * The commands of a session as short text, e.g. "r boot, r vbmeta, reset". Loader, address and path
     * arguments are left out, and file paths are reduced to their names.
     */
    static String summarize(List<String> args) {
        List<String> groups = new ArrayList<>();
        StringBuilder cur = null;
        for (int i = 0; i < args.size(); i++) {
            String a = args.get(i);
            if (a.startsWith("--")) { i++; continue; }              // "--verbose 1"
            if (a.equals("fdl")) { i += 2; continue; }             // fdl <file> <address>
            if (a.equals("exec_addr")) { i++; continue; }          // exec_addr <address>
            if (a.equals("exec")) continue;
            if (a.equals("path")) { i++; continue; }               // path <folder>
            if (VERBS.contains(a)) {
                if (cur != null) groups.add(cur.toString());
                cur = new StringBuilder(a);
            } else {
                if (cur == null) cur = new StringBuilder();
                if (cur.length() > 0) cur.append(' ');
                cur.append(a.contains("/") || a.contains("\\") ? baseName(a) : a);
            }
        }
        if (cur != null && cur.length() > 0) groups.add(cur.toString());
        return groups.isEmpty() ? "(no commands)" : join(groups, ", ");
    }

    private static String baseName(String path) {
        int cut = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        return path.substring(cut + 1);
    }

    /** One history line: local time, result, duration in seconds, and the command summary. */
    static String line(long startedMs, TimeZone tz, String result, long durationMs, String summary) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);
        f.setTimeZone(tz);
        return f.format(new Date(startedMs)) + "  " + clean(result) + "  " + (durationMs / 1000) + "s  " + clean(summary);
    }

    /** Tabs and line breaks would break the one-line format, so they become spaces. */
    static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ').trim();
    }

    /** Adds a line to the stored history and keeps only the newest {@link #MAX_LINES}. */
    static String appendTrimmed(String stored, String newLine) {
        List<String> lines = new ArrayList<>();
        if (stored != null) for (String l : stored.split("\n")) if (!l.trim().isEmpty()) lines.add(l);
        lines.add(newLine);
        while (lines.size() > MAX_LINES) lines.remove(0);
        return join(lines, "\n") + "\n";
    }

    /** The stored history with the newest entry first. */
    static String newestFirst(String stored) {
        List<String> lines = new ArrayList<>();
        if (stored != null) for (String l : stored.split("\n")) if (!l.trim().isEmpty()) lines.add(l);
        Collections.reverse(lines);
        return join(lines, "\n");
    }

    static String join(List<String> parts, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) { if (sb.length() > 0) sb.append(sep); sb.append(p); }
        return sb.toString();
    }

    static String read(File f) throws IOException {
        if (!f.isFile()) return "";
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) break;
                off += n;
            }
            return new String(b, 0, off, StandardCharsets.UTF_8);
        }
    }

    static void write(File f, String text) throws IOException {
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }
}
