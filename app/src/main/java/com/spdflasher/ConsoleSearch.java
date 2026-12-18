package com.spdflasher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Search and error-line helpers for the console. No Android dependency, so they are unit tested on the JVM. */
final class ConsoleSearch {
    private ConsoleSearch() {}

    /** Start offsets of each case-insensitive, non-overlapping match of {@code term}. An empty term has no matches. */
    static List<Integer> matches(CharSequence text, String term) {
        List<Integer> out = new ArrayList<>();
        if (text == null || term == null || term.isEmpty()) return out;
        String t = text.toString();
        int n = term.length();
        for (int i = 0; i + n <= t.length(); i++) {
            if (t.regionMatches(true, i, term, 0, n)) {
                out.add(i);
                i += n - 1;
            }
        }
        return out;
    }

    /** True for lines that report a problem. The same keywords colour the console red. */
    static boolean isErrorLine(String line) {
        String l = line.toLowerCase(Locale.US);
        return l.contains("error") || l.contains("fail") || l.contains("cannot") || l.contains("denied")
                || l.contains("not granted") || l.contains("did not come back");
    }

    /** Start offsets of the error lines, in order. */
    static List<Integer> errorLines(CharSequence text) {
        List<Integer> out = new ArrayList<>();
        String s = text.toString();
        int start = 0;
        while (start < s.length()) {
            int end = s.indexOf('\n', start);
            if (end < 0) end = s.length();
            if (isErrorLine(s.substring(start, end))) out.add(start);
            start = end + 1;
        }
        return out;
    }

    /**
     * Next index when stepping through {@code count} hits from {@code current} (-1 before the first step).
     * Wraps around at both ends. Returns -1 when there are no hits.
     */
    static int step(int count, int current, boolean forward) {
        if (count <= 0) return -1;
        if (current < 0) return forward ? 0 : count - 1;
        return forward ? (current + 1) % count : (current - 1 + count) % count;
    }
}
