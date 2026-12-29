// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.lumen.areas.Mkfs;

/** APEX payloads for the host tests, made of a folder as Android builds them ({@link Mkfs}). */
final class ApexPayload {
    private ApexPayload() {}

    static final Map<String, byte[]> CACHE = new HashMap<>();

    /** an APEX-like payload of a folder (4 KiB blocks, no journal, 256-byte inodes), cached by the folder's content (no code of the installer in it) */
    static synchronized byte[] apexPayload(File dir) throws IOException {
        String k = treeHash(dir);
        byte[] b = CACHE.get(k);
        if (b == null) {
            long size = Math.max(1L << 20, (treeBytes(dir) * 2 + (512 << 10) + 4095) / 4096 * 4096);
            b = Mkfs.image(dir, size, "-t", "ext4", "-b", "4096", "-O", "^has_journal", "-I", "256");
            CACHE.put(k, b);
        }
        return b;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static long treeBytes(File f) throws IOException {
        if (Files.isSymbolicLink(f.toPath())) return 64;
        if (!f.isDirectory()) return f.length() + 4096;
        long n = 4096;
        File[] k = f.listFiles();
        if (k != null) for (File x : k) n += treeBytes(x);
        return n;
    }

    static String treeHash(File dir) throws IOException {
        MessageDigest md = sha256();
        walk(dir, "", md);
        return Arrays.toString(md.digest());
    }

    static void walk(File f, String rel, MessageDigest md) throws IOException {
        md.update((rel + "\0").getBytes(StandardCharsets.UTF_8));
        if (Files.isSymbolicLink(f.toPath())) {
            md.update(("L" + Files.readSymbolicLink(f.toPath()) + "\0").getBytes(StandardCharsets.UTF_8));
        } else if (f.isDirectory()) {
            md.update((byte) 'D');
            String[] k = f.list();
            if (k == null) return;
            Arrays.sort(k);
            for (String x : k) walk(new File(f, x), rel + "/" + x, md);
        } else {
            md.update((byte) 'F');
            md.update(Files.readAllBytes(f.toPath()));
        }
    }
}
