package com.spdflasher;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;

/**
 * SHA-256 checksums for backup files. Each backup gets a sidecar file "name.ext.sha256" when a session that
 * wrote it succeeds; a restore compares the file with that checksum first. No Android dependency.
 */
final class BackupIntegrity {
    private BackupIntegrity() {}

    enum Verdict {
        /** The checksum matches. */
        OK,
        /** A checksum exists and the file does not match it (changed or damaged), or the checksum file is unreadable. */
        CHANGED,
        /** No checksum was ever written for this file (for example a backup made before checksums existed). */
        UNCHECKED
    }

    static final String SUFFIX = ".sha256";

    static File sidecar(File f) {
        return new File(f.getParentFile(), f.getName() + SUFFIX);
    }

    static boolean isSidecar(File f) {
        return f.getName().endsWith(SUFFIX);
    }

    static String sha256(File f) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new FileInputStream(f)) {
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            }
            StringBuilder sb = new StringBuilder(64);
            for (byte b : md.digest()) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is not available", e);
        }
    }

    /** Writes the checksum of {@code f} to its sidecar file. */
    static void stamp(File f) throws IOException {
        String hash = sha256(f);
        try (FileWriter w = new FileWriter(sidecar(f))) {
            w.write(hash + "  " + f.getName() + "\n");
        }
    }

    static Verdict check(File f) throws IOException {
        File s = sidecar(f);
        if (!s.isFile()) return Verdict.UNCHECKED;
        String want = null;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(s), StandardCharsets.UTF_8))) {
            String line = r.readLine();
            if (line != null) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length > 0 && parts[0].matches("[0-9a-fA-F]{64}")) want = parts[0];
            }
        }
        if (want == null) return Verdict.CHANGED;
        return want.equalsIgnoreCase(sha256(f)) ? Verdict.OK : Verdict.CHANGED;
    }
}
