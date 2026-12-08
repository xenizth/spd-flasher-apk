package com.spdflasher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Small string and name helpers with no Android dependency (so they can be unit tested on the JVM). */
final class Util {
    private Util() {}

    /** A partition name: letters, digits, underscore and dash only. Anything else never reaches a command line. */
    static final Pattern PART = Pattern.compile("^[A-Za-z0-9_\\-]+$");

    /** A load/exec address: hex with a 0x prefix, or plain decimal. */
    static final Pattern ADDR = Pattern.compile("^(0[xX][0-9a-fA-F]+|[0-9]+)$");

    static boolean validAddress(String s) {
        return s != null && ADDR.matcher(s).matches();
    }

    static String join(List<String> l) {
        StringBuilder sb = new StringBuilder();
        for (String s : l) { if (sb.length() > 0) sb.append(", "); sb.append(s); }
        return sb.toString();
    }

    /** "boot.img" -> "boot"; null if the result is not a valid partition name. */
    static String partFromName(String file) {
        int dot = file.lastIndexOf('.');
        String base = dot > 0 ? file.substring(0, dot) : file;
        return PART.matcher(base).matches() ? base : null;
    }

    static String sizeText(long b) {
        if (b >= 1L << 30) return String.format(Locale.US, "%.2f GB", b / (double) (1L << 30));
        if (b >= 1L << 20) return String.format(Locale.US, "%.1f MB", b / (double) (1L << 20));
        if (b >= 1L << 10) return String.format(Locale.US, "%.0f KB", b / (double) (1L << 10));
        return b + " B";
    }

    /** Splits on spaces, keeping "double quoted" or 'single quoted' parts together. */
    static List<String> tokenize(String s) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        char quote = 0;
        boolean has = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (quote != 0) {
                if (ch == quote) quote = 0; else cur.append(ch);
            } else if (ch == '"' || ch == '\'') {
                quote = ch; has = true;
            } else if (Character.isWhitespace(ch)) {
                if (cur.length() > 0 || has) { out.add(cur.toString()); cur.setLength(0); has = false; }
            } else {
                cur.append(ch);
            }
        }
        if (cur.length() > 0 || has) out.add(cur.toString());
        return out;
    }
}
