// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.dsuinstall;

import java.io.File;
import java.io.IOException;

import org.lumen.areas.Board;
import org.lumen.areas.RootBoard;

/** An ext4 in a file, made and mounted with the tools of the image: mke2fs formats the data of the projector too, and its modules are mounted the same way at every start. */
final class LoopDrive implements GoogleFile.Drive {
    private static final String BIN = "/system/bin/";
    private static final File AT = new File("/mnt/lumen_gapps_new");
    private static final int TRIES = 5;

    @Override public File open(File image, long blocks) throws IOException {
        // a run that was killed may have left it
        run("umount", "-l", AT.getPath());
        must("mke2fs", "-q", "-F", "-t", "ext4", "-b", "4096", "-I", "256", "-N", "1024", "-m", "0", "-O", "^has_journal,^resize_inode", image.getPath(), Long.toString(blocks));
        if (!AT.isDirectory() && !AT.mkdirs()) throw new IOException("cannot create " + AT);
        String device = loop(image);
        Board.Result mounted = run("mount", "-t", "ext4", "-o", "rw,nosuid,nodev,noatime", device, AT.getPath());
        // now the device goes by itself, at once or with the mount
        run("losetup", "-d", device);
        if (mounted.rc != 0) throw new IOException("mount: " + mounted.out.trim());
        return AT;
    }

    /** A device that the kernel has just made gets its node a moment later. */
    private static String loop(File image) throws IOException {
        Board.Result r = null;
        for (int i = 0; i < TRIES; i++) {
            r = run("losetup", "-f", "-s", image.getPath());
            String device = r.out.trim();
            if (r.rc == 0 && device.startsWith("/dev/block/loop")) return device;
            pause();
        }
        throw new IOException("losetup: " + r.out.trim());
    }

    @Override public void close() throws IOException {
        Board.Result r = null;
        for (int i = 0; i < TRIES; i++) {
            r = run("umount", AT.getPath());
            if (r.rc == 0 || !isMounted()) return;
            pause();
        }
        throw new IOException("umount: " + r.out.trim());
    }

    private static boolean isMounted() { return run("mountpoint", "-q", AT.getPath()).rc == 0; }

    private static void pause() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException e) {
            // nobody interrupts it
        }
    }

    private static void must(String... words) throws IOException {
        Board.Result r = run(words);
        if (r.rc != 0) throw new IOException(words[0] + " (" + r.rc + "): " + r.out.trim());
    }

    private static Board.Result run(String... words) {
        words[0] = BIN + words[0];
        return RootBoard.exec(120, words);
    }
}
