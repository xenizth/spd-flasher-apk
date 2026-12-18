package com.spdflasher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class ConsoleSearchTest {

    @Test public void findsEveryCaseInsensitiveMatchWithItsOffset() {
        assertEquals(Arrays.asList(0, 9), ConsoleSearch.matches("Boot ok, boot done", "boot"));
    }

    @Test public void matchesDoNotOverlap() {
        assertEquals(Arrays.asList(0, 2), ConsoleSearch.matches("aaaaa", "aa"));
    }

    @Test public void emptyOrMissingTermHasNoMatches() {
        assertTrue(ConsoleSearch.matches("anything", "").isEmpty());
        assertTrue(ConsoleSearch.matches("anything", null).isEmpty());
        assertTrue(ConsoleSearch.matches("anything", "zzz").isEmpty());
    }

    @Test public void errorKeywordsMarkErrorLines() {
        assertTrue(ConsoleSearch.isErrorLine("Write FAILED for boot"));
        assertTrue(ConsoleSearch.isErrorLine("USB permission DENIED"));
        assertTrue(ConsoleSearch.isErrorLine("device did not come back"));
        assertFalse(ConsoleSearch.isErrorLine("partition written"));
    }

    @Test public void errorLinesReturnTheStartOfEachProblemLine() {
        String text = "ok line\nerror on boot\nfine\ncannot open file\n";
        assertEquals(Arrays.asList(8, 27), ConsoleSearch.errorLines(text));
    }

    @Test public void stepWrapsAroundInBothDirections() {
        assertEquals(-1, ConsoleSearch.step(0, -1, true));
        assertEquals(0, ConsoleSearch.step(3, -1, true));
        assertEquals(2, ConsoleSearch.step(3, -1, false));
        assertEquals(1, ConsoleSearch.step(3, 0, true));
        assertEquals(0, ConsoleSearch.step(3, 2, true));
        assertEquals(2, ConsoleSearch.step(3, 0, false));
        assertEquals(0, ConsoleSearch.step(1, 0, true));
    }

    @Test public void noErrorsGivesAnEmptyList() {
        assertEquals(Collections.<Integer>emptyList(), ConsoleSearch.errorLines("all good\nfine\n"));
    }
}
