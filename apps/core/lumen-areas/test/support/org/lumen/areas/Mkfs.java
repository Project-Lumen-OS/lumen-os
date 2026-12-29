// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.areas;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Real ext4 images for the host tests, made by mke2fs -d from a folder: the Android platform-tools mke2fs or e2fsprogs. -Dmke2fs=PATH or $MKE2FS picks one;
 * otherwise PATH and the usual Homebrew / Android SDK places are searched. No mke2fs = the tests that need it fail (never a silent skip).
 */
public final class Mkfs {
    private Mkfs() {}

    private static String tool() throws IOException {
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
    public static byte[] image(File src, long size, String... opts) throws IOException {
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
}
