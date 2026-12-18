package com.spdflasher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class BackupIntegrityTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private File write(String name, String text) throws Exception {
        File f = new File(tmp.getRoot(), name);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes("UTF-8"));
        }
        return f;
    }

    @Test public void sha256MatchesKnownVector() throws Exception {
        // SHA-256("abc") from FIPS 180-2
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                BackupIntegrity.sha256(write("abc.bin", "abc")));
    }

    @Test public void noSidecarMeansUnchecked() throws Exception {
        assertEquals(BackupIntegrity.Verdict.UNCHECKED, BackupIntegrity.check(write("boot.bin", "data")));
    }

    @Test public void stampThenCheckIsOk() throws Exception {
        File f = write("boot.bin", "some backup bytes");
        BackupIntegrity.stamp(f);
        assertTrue(BackupIntegrity.sidecar(f).isFile());
        assertEquals("boot.bin.sha256", BackupIntegrity.sidecar(f).getName());
        assertEquals(BackupIntegrity.Verdict.OK, BackupIntegrity.check(f));
    }

    @Test public void changedFileIsCaught() throws Exception {
        File f = write("boot.bin", "original");
        BackupIntegrity.stamp(f);
        try (FileOutputStream out = new FileOutputStream(f)) {   // damage the backup
            out.write("0riginal".getBytes("UTF-8"));
        }
        assertEquals(BackupIntegrity.Verdict.CHANGED, BackupIntegrity.check(f));
    }

    @Test public void damagedChecksumFileIsCaught() throws Exception {
        File f = write("boot.bin", "data");
        try (FileOutputStream out = new FileOutputStream(BackupIntegrity.sidecar(f))) {
            out.write("not a hash\n".getBytes("UTF-8"));
        }
        assertEquals(BackupIntegrity.Verdict.CHANGED, BackupIntegrity.check(f));
    }

    @Test public void sidecarFilesAreRecognised() throws Exception {
        assertTrue(BackupIntegrity.isSidecar(new File("boot.bin.sha256")));
        assertFalse(BackupIntegrity.isSidecar(new File("boot.bin")));
    }
}
