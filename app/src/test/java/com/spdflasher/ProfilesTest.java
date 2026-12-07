package com.spdflasher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.Test;

/** Checks the chipset table the Device tab fills its address fields from. */
public class ProfilesTest {
    private static final Pattern HEX = Pattern.compile("^0[xX][0-9a-fA-F]+$");

    @Test public void findReturnsKnownChipsAndNullForUnknown() {
        assertNotNull(Profiles.find("ums9230"));
        assertNotNull(Profiles.find("custom"));
        assertNull(Profiles.find("not-a-chip"));
        assertNull(Profiles.find(null));
    }

    @Test public void chipIdsAreUnique() {
        Set<String> seen = new HashSet<>();
        for (Profiles.Chip c : Profiles.CHIPS) assertTrue("duplicate id " + c.id, seen.add(c.id));
    }

    @Test public void everyChipHasALabelAndAtLeastOneBrand() {
        for (Profiles.Chip c : Profiles.CHIPS) {
            assertTrue(c.id + " label", c.label != null && !c.label.isEmpty());
            assertTrue(c.id + " brands", c.brands != null && c.brands.length > 0);
        }
    }

    @Test public void filledAddressesAreHexNumbers() {
        for (Profiles.Chip c : Profiles.CHIPS) {
            for (String a : new String[]{c.fdl1, c.fdl2, c.exec, c.execAlt}) {
                assertNotNull(c.id, a);
                if (!a.isEmpty()) assertTrue(c.id + " address " + a, HEX.matcher(a).matches());
            }
        }
    }

    @Test public void ums9230KeepsTheDocumentedAddresses() {
        Profiles.Chip c = Profiles.find("ums9230");
        assertEquals("0x65000800", c.fdl1);
        assertEquals("0x9efffe00", c.fdl2);
        assertEquals("0x65015f08", c.exec);
        assertEquals("0x65015f48", c.execAlt);
    }

    @Test public void customAndUms312StartEmptySoTheUserMustFillThem() {
        for (String id : new String[]{"custom", "ums312"}) {
            Profiles.Chip c = Profiles.find(id);
            assertEquals(id, "", c.fdl1);
            assertEquals(id, "", c.fdl2);
            assertEquals(id, "", c.exec);
            assertEquals(id, "", c.execAlt);
        }
    }
}
