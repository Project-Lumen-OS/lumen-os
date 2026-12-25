// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Real ext4 images for the host tests, made by mke2fs -d from a folder (the way APEX payloads are built): the
 * Android platform-tools mke2fs or e2fsprogs. -Dmke2fs=PATH or $MKE2FS picks one; otherwise PATH and the usual
 * Homebrew / Android SDK places are searched. No mke2fs = the tests that need it fail (never a silent skip).
 */
final class Mkfs {
    private Mkfs() {}

    static String tool() throws IOException {
        List<String> c = new ArrayList<>();
        String p = System.getProperty("mke2fs", "");
        if (!p.isEmpty()) c.add(p);
        String e = System.getenv("MKE2FS");
        if (e != null && !e.isEmpty()) c.add(e);
        String path = System.getenv("PATH");
        if (path != null) for (String d : path.split(":")) c.add(d + "/mke2fs");
        c.add("/opt/homebrew/opt/e2fsprogs/sbin/mke2fs");
        c.add("/usr/local/opt/e2fsprogs/sbin/mke2fs");
        c.add(System.getProperty("user.home") + "/Library/Android/sdk/platform-tools/mke2fs");
        c.add("/sbin/mke2fs");
        c.add("/usr/sbin/mke2fs");
        for (String x : c) if (new File(x).canExecute()) return x;
        throw new IOException("no mke2fs (brew install e2fsprogs, or -Dmke2fs=PATH): the ext4 APEX fixtures need it");
    }

    /** an ext4 image of src made by mke2fs -d with these options, size bytes */
    static byte[] image(File src, long size, String... opts) throws IOException {
        File img = File.createTempFile("ext4_", ".img");
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(tool());
            cmd.add("-q");
            cmd.add("-F");
            Collections.addAll(cmd, opts);
            cmd.add("-d");
            cmd.add(src.getPath());
            cmd.add(img.getPath());
            cmd.add((size / 1024) + "k");
            Process pr = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int rc;
            try { rc = pr.waitFor(); } catch (InterruptedException x) { throw new IOException(x); }
            if (rc != 0) throw new IOException("mke2fs " + cmd + ": " + out.trim());
            return Files.readAllBytes(img.toPath());
        } finally {
            Files.deleteIfExists(img.toPath());
        }
    }

    static final Map<String, byte[]> CACHE = new HashMap<>();

    /** an APEX-like payload of a folder (4 KiB blocks, no journal, 256-byte inodes), cached by the folder's content (no code of the installer in it) */
    static synchronized byte[] apexPayload(File dir) throws IOException {
        String k = treeHash(dir);
        byte[] b = CACHE.get(k);
        if (b == null) {
            long size = Math.max(1L << 20, (treeBytes(dir) * 2 + (512 << 10) + 4095) / 4096 * 4096);
            b = image(dir, size, "-t", "ext4", "-b", "4096", "-O", "^has_journal", "-I", "256");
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
